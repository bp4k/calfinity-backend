package net.bp4k.locationlens.caldav;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import javax.xml.namespace.QName;
import javax.xml.parsers.DocumentBuilderFactory;
import jakarta.servlet.http.HttpServletRequest;
import net.bp4k.locationlens.dto.CalendarResponse;
import net.bp4k.locationlens.enums.CalendarRole;
import net.bp4k.locationlens.service.CalendarService;
import net.bp4k.locationlens.service.EventService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.w3c.dom.*;

@RestController
public class CalDavController {
    private static final String DAV = "DAV:", CAL = "urn:ietf:params:xml:ns:caldav", CS = "http://calendarserver.org/ns/";
    private static final String ROOT = "/caldav/", HOME = ROOT + "calendars/", PRINCIPAL = ROOT + "principals/me/";
    private static final String ALLOW = "OPTIONS, GET, HEAD, PROPFIND, REPORT, PUT, DELETE";
    private static final int MAX_BODY = 262144;
    private final CalDavService service;
    private final CalendarService calendars;
    public CalDavController(CalDavService service, CalendarService calendars) { this.service = service; this.calendars = calendars; }
    private record Target(String path, String calendar, String name) { boolean object() { return name != null; } }

    @RequestMapping("/.well-known/caldav")
    public ResponseEntity<String> discovery() { return response(307).header("Location", ROOT).build(); }

    @RequestMapping(value={"/caldav", "/caldav/", "/caldav/**"}, method=RequestMethod.OPTIONS)
    public ResponseEntity<String> options() { return response(200).header("Allow", ALLOW).build(); }

    @RequestMapping({"/caldav", "/caldav/", "/caldav/**"})
    public ResponseEntity<String> dav(HttpServletRequest request, Authentication authentication) throws java.io.IOException {
        String user = authentication.getName();
        Target target = target(request.getRequestURI());
        String method = request.getMethod();
        if (method.equals("OPTIONS")) return response(200).header("Allow", ALLOW).build();
        if (!target.object() && !request.getRequestURI().endsWith("/")) return response(307).header("Location", target.path()).build();
        if (target.calendar() != null) calendars.getCalendar(user, target.calendar());
        return switch (method) {
            case "PROPFIND" -> propfind(user, target, request);
            case "REPORT" -> report(user, target, xml(request));
            case "GET", "HEAD" -> read(user, target, request);
            case "PUT" -> {
                requireObject(target);
                String type = request.getContentType();
                if (type != null && !type.toLowerCase(Locale.ROOT).startsWith("text/calendar")) throw CalDavService.error(415, "Use text/calendar.");
                var saved = service.put(user, target.calendar(), target.name(), body(request), request.getHeader("If-Match"), request.getHeader("If-None-Match"));
                // Do not return an ETag on PUT: the iCalendar parser may normalize submitted bytes.
                yield response(saved.created() ? 201 : 204).header("Location", target.path()).build();
            }
            case "DELETE" -> {
                requireObject(target);
                service.delete(user, target.calendar(), target.name(), request.getHeader("If-Match"));
                yield response(204).build();
            }
            default -> response(405).header("Allow", ALLOW).build();
        };
    }
    private ResponseEntity<String> read(String user, Target target, HttpServletRequest request) {
        requireObject(target);
        var resource = find(user, target);
        if (CalDavService.matches(request.getHeader("If-None-Match"), resource.etag(), true)) return response(304).eTag(resource.etag()).build();
        return response(200).contentType(MediaType.parseMediaType("text/calendar;charset=UTF-8"))
                .eTag(resource.etag()).lastModified(resource.modified()).body(request.getMethod().equals("HEAD") ? null : resource.data());
    }
    private CalDavService.Resource find(String user, Target target) {
        return service.resources(user, target.calendar()).stream().filter(resource -> resource.name().equals(target.name()))
                .findFirst().orElseThrow(() -> CalDavService.error(404, "Event not found."));
    }
    private ResponseEntity<String> propfind(String user, Target target, HttpServletRequest request) throws java.io.IOException {
        String depth = request.getHeader("Depth");
        if (!Set.of("0", "1").contains(depth == null ? "infinity" : depth)) throw CalDavService.error(403, "Use Depth 0 or 1.");
        Element document = xml(request);
        if (document != null && (!DAV.equals(document.getNamespaceURI()) || !document.getLocalName().equals("propfind"))) throw CalDavService.error(400, "Expected DAV propfind.");
        List<QName> requested = properties(document);
        StringBuilder result = new StringBuilder();
        append(result, user, target, requested, null);
        if (depth.equals("1") && !target.object()) {
            if (target.path().equals(ROOT)) {
                append(result, user, new Target(PRINCIPAL, null, null), requested, null);
                append(result, user, new Target(HOME, null, null), requested, null);
            } else if (target.path().equals(HOME)) {
                for (var calendar : calendars.getUserCalendars(user)) append(result, user,
                        new Target(HOME + calendar.id() + "/", calendar.id(), null), requested, null);
            } else if (target.calendar() != null) {
                for (var resource : service.resources(user, target.calendar())) append(result, user,
                        new Target(target.path() + resource.name(), target.calendar(), resource.name()), requested, resource);
            }
        }
        return multistatus(result);
    }
    private ResponseEntity<String> report(String user, Target target, Element root) {
        if (root == null || !CAL.equals(root.getNamespaceURI()) || !Set.of("calendar-query", "calendar-multiget").contains(root.getLocalName()))
            throw CalDavService.error(403, "Unsupported report. Use calendar-query or calendar-multiget.");
        if (target.calendar() == null || target.object()) throw CalDavService.error(403, "Reports require a calendar collection.");
        for (String unsupported : List.of("expand", "limit-recurrence-set", "prop-filter", "param-filter", "is-not-defined")) {
            if (root.getElementsByTagNameNS(CAL, unsupported).getLength() > 0) throw CalDavService.error(403, "Unsupported report filter or calendar-data transformation.");
        }
        List<QName> requested = properties(root);
        StringBuilder result = new StringBuilder();
        if (root.getLocalName().equals("calendar-multiget")) {
            NodeList hrefs = root.getElementsByTagNameNS(DAV, "href");
            if (hrefs.getLength() > 1000) throw CalDavService.error(413, "Too many hrefs.");
            var resources = service.resources(user, target.calendar());
            for (int index = 0; index < hrefs.getLength(); index++) {
                String path;
                try { path = URI.create(hrefs.item(index).getTextContent().trim()).getPath(); }
                catch (IllegalArgumentException error) { throw CalDavService.error(400, "Invalid href."); }
                String name = path != null && path.startsWith(target.path()) ? path.substring(target.path().length()) : "";
                var found = resources.stream().filter(resource -> resource.name().equals(name)).findFirst();
                if (found.isEmpty()) result.append("<d:response><d:href>").append(escape(path == null ? "" : path)).append("</d:href><d:status>HTTP/1.1 404 Not Found</d:status></d:response>");
                else append(result, user, new Target(target.path() + name, target.calendar(), name), requested, found.get());
            }
        } else {
            NodeList filters = root.getElementsByTagNameNS(CAL, "comp-filter");
            for (int index = 0; index < filters.getLength(); index++) {
                String name = ((Element) filters.item(index)).getAttribute("name");
                if (!Set.of("VCALENDAR", "VEVENT").contains(name)) return multistatus(result);
            }
            NodeList ranges = root.getElementsByTagNameNS(CAL, "time-range");
            if (ranges.getLength() > 1) throw CalDavService.error(403, "One VEVENT time range is supported.");
            Element range = ranges.getLength() == 0 ? null : (Element) ranges.item(0);
            Instant start = range == null ? null : instant(range.getAttribute("start"));
            Instant end = range == null ? null : instant(range.getAttribute("end"));
            for (var resource : service.query(user, target.calendar(), start, end)) append(result, user,
                    new Target(target.path() + resource.name(), target.calendar(), resource.name()), requested, resource);
        }
        return multistatus(result);
    }
    private void append(StringBuilder out, String user, Target target, List<QName> requested, CalDavService.Resource supplied) {
        Map<QName, String> values = new LinkedHashMap<>();
        boolean object = target.object();
        CalDavService.Resource resource = object ? (supplied == null ? find(user, target) : supplied) : null;
        CalendarResponse calendar = target.calendar() == null ? null : calendars.getCalendar(user, target.calendar());
        boolean writable = calendar != null && calendar.currentUserRole() != CalendarRole.VIEWER;
        values.put(new QName(DAV, "resourcetype"), object ? "" : "<d:collection/>" + (calendar != null ? "<c:calendar/>" : target.path().equals(PRINCIPAL) ? "<d:principal/>" : ""));
        values.put(new QName(DAV, "displayname"), escape(object ? resource.event().title() : calendar != null ? calendar.name() : "Calfinity"));
        values.put(new QName(DAV, "current-user-principal"), "<d:href>" + PRINCIPAL + "</d:href>");
        values.put(new QName(CAL, "calendar-home-set"), "<d:href>" + HOME + "</d:href>");
        values.put(new QName(DAV, "principal-URL"), "<d:href>" + PRINCIPAL + "</d:href>");
        values.put(new QName(DAV, "current-user-privilege-set"), "<d:privilege><d:read/></d:privilege>" + (writable ? "<d:privilege><d:write-content/></d:privilege><d:privilege><d:bind/></d:privilege><d:privilege><d:unbind/></d:privilege>" : ""));
        if (object) {
            values.put(new QName(DAV, "getetag"), escape(resource.etag()));
            values.put(new QName(DAV, "getcontenttype"), "text/calendar; charset=UTF-8");
            values.put(new QName(DAV, "getcontentlength"), String.valueOf(resource.data().getBytes(StandardCharsets.UTF_8).length));
            values.put(new QName(DAV, "getlastmodified"), DateTimeFormatter.RFC_1123_DATE_TIME.format(resource.modified().atZone(ZoneOffset.UTC)));
            values.put(new QName(CAL, "calendar-data"), escape(resource.data()));
        } else if (calendar != null) {
            String tag = service.resources(user, calendar.id()).stream().map(item -> item.name() + item.etag()).sorted().reduce("", String::concat);
            values.put(new QName(CS, "getctag"), CalDavStore.hash(tag));
            values.put(new QName(CAL, "calendar-description"), escape(calendar.name()));
            values.put(new QName(CAL, "supported-calendar-component-set"), "<c:comp name=\"VEVENT\"/>");
            values.put(new QName(CAL, "supported-calendar-data"), "<c:calendar-data content-type=\"text/calendar\" version=\"2.0\"/>");
            values.put(new QName(CAL, "max-resource-size"), String.valueOf(MAX_BODY));
            values.put(new QName(DAV, "supported-report-set"), "<d:supported-report><d:report><c:calendar-query/></d:report></d:supported-report><d:supported-report><d:report><c:calendar-multiget/></d:report></d:supported-report>");
        }
        List<QName> names = requested == null ? new ArrayList<>(values.keySet()) : requested;
        StringBuilder success = new StringBuilder(), missing = new StringBuilder();
        for (QName name : names) {
            String value = values.get(name);
            (value == null ? missing : success).append("<p:").append(name.getLocalPart()).append(" xmlns:p=\"")
                    .append(escape(name.getNamespaceURI())).append("\">").append(value == null ? "" : value)
                    .append("</p:").append(name.getLocalPart()).append(">");
        }
        out.append("<d:response><d:href>").append(escape(target.path())).append("</d:href>");
        if (!success.isEmpty()) out.append("<d:propstat><d:prop>").append(success).append("</d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>");
        if (!missing.isEmpty()) out.append("<d:propstat><d:prop>").append(missing).append("</d:prop><d:status>HTTP/1.1 404 Not Found</d:status></d:propstat>");
        out.append("</d:response>");
    }
    private static List<QName> properties(Element root) {
        if (root == null) return null;
        NodeList props = root.getElementsByTagNameNS(DAV, "prop");
        if (props.getLength() == 0) return null;
        List<QName> result = new ArrayList<>();
        for (Node child = props.item(0).getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element element) result.add(new QName(element.getNamespaceURI() == null ? "" : element.getNamespaceURI(), element.getLocalName()));
        }
        return result;
    }
    private static Target target(String raw) {
        String path = URI.create(raw).getPath();
        if (path.equals("/caldav") || path.equals(ROOT)) return new Target(ROOT, null, null);
        if (path.equals(HOME) || path.equals(HOME.substring(0, HOME.length()-1))) return new Target(HOME, null, null);
        if (path.equals(PRINCIPAL) || path.equals(PRINCIPAL.substring(0, PRINCIPAL.length()-1))) return new Target(PRINCIPAL, null, null);
        if (!path.startsWith(HOME)) throw CalDavService.error(404, "Resource not found.");
        String[] parts = path.substring(HOME.length()).split("/", -1);
        if (parts.length > 2 || !parts[0].matches("[a-fA-F0-9-]{36}")) throw CalDavService.error(404, "Resource not found.");
        String name = parts.length == 2 && !parts[1].isEmpty() ? parts[1] : null;
        if (name != null && !name.matches("[A-Za-z0-9_.@-]{1,240}\\.ics")) throw CalDavService.error(404, "Invalid object name.");
        return new Target(HOME + parts[0] + "/" + (name == null ? "" : name), parts[0], name);
    }
    private static void requireObject(Target target) { if (!target.object()) throw CalDavService.error(405, "Use the web application to manage calendar collections."); }
    private static Instant instant(String text) {
        if (text.isEmpty()) return null;
        try { return LocalDateTime.parse(text, DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss'Z'").withResolverStyle(java.time.format.ResolverStyle.STRICT)).toInstant(ZoneOffset.UTC); }
        catch (DateTimeException error) { throw CalDavService.error(400, "Use UTC time ranges."); }
    }
    private static String body(HttpServletRequest request) throws java.io.IOException {
        byte[] bytes = request.getInputStream().readNBytes(MAX_BODY + 1);
        if (bytes.length > MAX_BODY) throw CalDavService.error(413, "Resource is too large.");
        return new String(bytes, StandardCharsets.UTF_8);
    }
    private static Element xml(HttpServletRequest request) throws java.io.IOException {
        String text = body(request);
        if (text.isBlank()) return null;
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            return factory.newDocumentBuilder().parse(new org.xml.sax.InputSource(new java.io.StringReader(text))).getDocumentElement();
        } catch (Exception error) { throw CalDavService.error(400, "Provide safe, well-formed XML."); }
    }
    private static String escape(String text) {
        StringBuilder clean = new StringBuilder();
        text.codePoints().forEach(point -> clean.appendCodePoint(point == 9 || point == 10 || point == 13 || point >= 32 && point <= 0xD7FF || point >= 0xE000 && point <= 0xFFFD || point >= 0x10000 && point <= 0x10FFFF ? point : 0xFFFD));
        return clean.toString().replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;");
    }
    private static ResponseEntity.BodyBuilder response(int status) { return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).header("DAV", "1, calendar-access"); }
    private static ResponseEntity<String> multistatus(StringBuilder responses) {
        return response(207).contentType(MediaType.parseMediaType("application/xml;charset=UTF-8"))
                .body("<?xml version=\"1.0\" encoding=\"UTF-8\"?><d:multistatus xmlns:d=\"DAV:\" xmlns:c=\"" + CAL + "\">" + responses + "</d:multistatus>");
    }
    @ExceptionHandler(EventService.InvalidEventException.class)
    public ResponseEntity<String> invalid(EventService.InvalidEventException error) { return failure(422, error.getMessage()); }
    @ExceptionHandler({OptimisticLockingFailureException.class, DataIntegrityViolationException.class})
    public ResponseEntity<String> conflict(RuntimeException error) { return failure(412, "Resource changed. Reload before writing."); }
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<String> status(ResponseStatusException error) { return failure(error.getStatusCode().value(), error.getReason() == null ? "Request failed." : error.getReason()); }
    private static ResponseEntity<String> failure(int status, String message) {
        return response(status).contentType(MediaType.APPLICATION_XML).body("<d:error xmlns:d=\"DAV:\"><d:responsedescription>" + escape(message) + "</d:responsedescription></d:error>");
    }
}
