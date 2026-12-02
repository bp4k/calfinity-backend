package net.bp4k.locationlens.caldav;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import net.bp4k.locationlens.dto.*;
import net.bp4k.locationlens.entity.*;
import net.bp4k.locationlens.enums.*;
import net.bp4k.locationlens.repository.*;
import net.bp4k.locationlens.service.*;
import net.bp4k.locationlens.support.SharingFixtures;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Transactional
class CalDavControllerTest {
    @Autowired MockMvc mvc;
    @Autowired CalDavStore store;
    @Autowired JdbcTemplate jdbc;
    @Autowired CalendarRepository calendars;
    @Autowired CalendarMembershipRepository memberships;
    @Autowired EventService events;
    @Autowired EventRepository eventRepository;
    @Autowired SharingFixtures fixtures;
    @Autowired jakarta.persistence.EntityManager entityManager;
    private CalendarEntity calendar;
    private String auth, path;
    private static final String OWNER = "dav-owner";
    private static final Map<String,String> NS = Map.of("d", "DAV:", "c", "urn:ietf:params:xml:ns:caldav");
    @BeforeAll void migrate() { new ResourceDatabasePopulator(new ClassPathResource("db/migration/V8__create_caldav_tables.sql")).execute(jdbc.getDataSource()); }
    @BeforeEach void setup() {
        calendar = calendars.saveAndFlush(new CalendarEntity(OWNER, "Personal & shared", CalendarType.GROUP, "#4285F4"));
        auth = credential(OWNER);
        path = "/caldav/calendars/" + calendar.getId() + "/";
    }
    private String credential(String user) {
        var secret = store.createCredential(user);
        return "Basic " + Base64.getEncoder().encodeToString((secret.id() + ":" + secret.password()).getBytes(StandardCharsets.UTF_8));
    }
    private MockHttpServletRequestBuilder dav(String method, String url) { return request(method, java.net.URI.create(url)).header("Authorization", auth); }
    private static String ics(String uid, String title, String dates, String extra) {
        return "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//Test//EN\r\nBEGIN:VEVENT\r\nUID:" + uid + "\r\nDTSTAMP:20270401T000000Z\r\nSUMMARY:" + title + "\r\n" + dates + extra + "END:VEVENT\r\nEND:VCALENDAR\r\n";
    }
    private static String timed(String title) { return ics("phone-uid", title, "DTSTART;TZID=America/New_York:20270405T100000\r\nDTEND;TZID=America/New_York:20270405T110000\r\n", ""); }
    private String etag(String url) throws Exception { return mvc.perform(dav("GET",url)).andExpect(status().isOk()).andReturn().getResponse().getHeader("ETag"); }
    private String query(String filter) { return "<c:calendar-query xmlns:d=\"DAV:\" xmlns:c=\"urn:ietf:params:xml:ns:caldav\"><d:prop><d:getetag/><c:calendar-data/></d:prop><c:filter><c:comp-filter name=\"VCALENDAR\"><c:comp-filter name=\"VEVENT\">" + filter + "</c:comp-filter></c:comp-filter></c:filter></c:calendar-query>"; }

    @Test void discoveryChallengesMalformedAndRevokedCredentials() throws Exception {
        mvc.perform(request("PROPFIND", java.net.URI.create("/.well-known/caldav"))).andExpect(status().isTemporaryRedirect()).andExpect(header().string("Location", "/caldav/"));
        mvc.perform(request("PROPFIND", java.net.URI.create("/caldav/"))).andExpect(status().isUnauthorized()).andExpect(header().exists("WWW-Authenticate"));
        mvc.perform(request("PROPFIND", java.net.URI.create("/caldav/")).header("Authorization", "Basic !!!")).andExpect(status().isUnauthorized());
        mvc.perform(dav("OPTIONS", "/caldav/")).andExpect(status().isOk()).andExpect(header().string("DAV", "1, calendar-access"));
        jdbc.update("DELETE FROM caldav_credentials WHERE user_id=?", OWNER);
        mvc.perform(dav("OPTIONS", "/caldav/")).andExpect(status().isUnauthorized());
    }
    @Test void credentialManagementRequiresJwtAndNeverListsPasswords() throws Exception {
        mvc.perform(get("/api/v1/caldav-credentials")).andExpect(status().isUnauthorized());
        String body = mvc.perform(post("/api/v1/caldav-credentials").with(jwt().jwt(t -> t.subject("device-user"))))
                .andExpect(status().isCreated()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.password").isString()).andReturn().getResponse().getContentAsString();
        var data = JsonMapper.builder().build().readTree(body);
        String id = data.get("id").asText(), password = data.get("password").asText();
        assertEquals("device-user", store.authenticate(id, password).orElseThrow());
        assertNotEquals(password, jdbc.queryForObject("SELECT password_hash FROM caldav_credentials WHERE id=?", String.class, id));
        mvc.perform(get("/api/v1/caldav-credentials").with(jwt().jwt(t -> t.subject("device-user"))))
                .andExpect(jsonPath("$[0].id").value(id)).andExpect(jsonPath("$[0].password").doesNotExist());
        mvc.perform(delete("/api/v1/caldav-credentials/"+id).with(jwt().jwt(t -> t.subject(OWNER)))).andExpect(status().isNoContent());
        assertTrue(store.authenticate(id, password).isPresent());
        mvc.perform(delete("/api/v1/caldav-credentials/"+id).with(jwt().jwt(t -> t.subject("device-user")))).andExpect(status().isNoContent());
        assertTrue(store.authenticate(id, password).isEmpty());
        assertTrue(store.authenticate(id, "bad").isEmpty());
    }
    @Test void principalHomeAndCalendarDiscoveryUseValidMultistatus() throws Exception {
        mvc.perform(dav("PROPFIND", "/caldav/").header("Depth", "0").content("<d:propfind xmlns:d=\"DAV:\"><d:prop><d:current-user-principal/><d:unknown/></d:prop></d:propfind>"))
                .andExpect(status().isMultiStatus()).andExpect(xpath("//d:current-user-principal/d:href",NS).string("/caldav/principals/me/"))
                .andExpect(xpath("//d:propstat[d:status='HTTP/1.1 404 Not Found']/d:prop/d:unknown",NS).exists());
        mvc.perform(dav("PROPFIND", "/caldav/principals/me/").header("Depth", "0"))
                .andExpect(status().isMultiStatus()).andExpect(xpath("//c:calendar-home-set/d:href",NS).string("/caldav/calendars/"));
        mvc.perform(dav("PROPFIND", "/caldav/calendars/").header("Depth", "1"))
                .andExpect(status().isMultiStatus()).andExpect(xpath("//d:resourcetype/c:calendar",NS).exists())
                .andExpect(xpath("//d:response[d:href='"+path+"']/d:propstat/d:prop/d:displayname",NS).string("Personal & shared"));
    }
    @Test void phoneCreatesReadsUpdatesAndDeletesTheSameWebEvent() throws Exception {
        String url = path + "phone.ics";
        mvc.perform(dav("PUT",url).header("If-None-Match", "*").contentType("text/calendar").content(timed("Phone event"))).andExpect(status().isCreated());
        EventResponse first = events.getEvents(OWNER,calendar.getId()).getFirst();
        assertEquals("Phone event",first.title()); assertEquals("America/New_York",first.timeZone());
        assertEquals("10:00",first.sourceStart().time());
        String tag = etag(url);
        mvc.perform(dav("GET",url).header("If-None-Match", tag)).andExpect(status().isNotModified());
        mvc.perform(dav("HEAD",url)).andExpect(status().isOk()).andExpect(content().string(""));
        mvc.perform(dav("PUT",url).header("If-Match",tag).contentType("text/calendar").content(timed("Changed on phone"))).andExpect(status().isNoContent());
        assertEquals("Changed on phone",events.getEvent(OWNER,first.id()).title());
        assertNotEquals(tag,etag(url));
        mvc.perform(dav("DELETE",url).header("If-Match",etag(url))).andExpect(status().isNoContent());
        assertTrue(events.getEvents(OWNER,calendar.getId()).isEmpty());
        mvc.perform(dav("GET",url)).andExpect(status().isNotFound());
        mvc.perform(dav("PUT",url).header("If-None-Match","*").content(timed("Recreated"))).andExpect(status().isCreated());
    }
    @Test void webChangesInvalidatePhoneEtagsAndPreserveUnknownMetadata() throws Exception {
        String url=path+"metadata.ics";
        String body=timed("Phone").replace("END:VEVENT", "X-DEVICE-METADATA:keep-me\r\nBEGIN:VALARM\r\nACTION:DISPLAY\r\nTRIGGER:-PT10M\r\nDESCRIPTION:Reminder\r\nEND:VALARM\r\nEND:VEVENT");
        mvc.perform(dav("PUT",url).content(body)).andExpect(status().isCreated());
        String tag=etag(url);
        EventResponse first=events.getEvents(OWNER,calendar.getId()).getFirst();
        events.updateEvent(OWNER,first.id(),new UpdateEventRequest(calendar.getId(),"Changed on web",first.description(),first.location(),first.allDay(),first.timeZone(),first.sourceSystem(),first.sourceStart(),first.sourceEnd(),null,first.version()));
        mvc.perform(dav("PUT",url).header("If-Match",tag).content(timed("Stale phone"))).andExpect(status().isPreconditionFailed());
        mvc.perform(dav("DELETE",url).header("If-Match",tag)).andExpect(status().isPreconditionFailed());
        mvc.perform(dav("GET",url)).andExpect(content().string(org.hamcrest.Matchers.containsString("SUMMARY:Changed on web")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("X-DEVICE-METADATA:keep-me")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("BEGIN:VALARM")));
        mvc.perform(dav("PUT",url).content(timed("Unsafe"))).andExpect(status().is(428));
        mvc.perform(dav("PUT",url).header("If-None-Match","*").content(timed("Duplicate"))).andExpect(status().isPreconditionFailed());
    }
    @Test void webCreatedSeriesHaveOneStableResourceAndRangeQueriesMatchOccurrences() throws Exception {
        var rule=new RecurrenceRuleDto(RecurrenceFrequency.WEEKLY,1,null,3,null);
        var event=events.createEvent(OWNER,new CreateEventRequest(calendar.getId(),"Weekly",null,null,true,null,CalendarSystem.GREGORIAN,new SourceDateDto(2027,4,5,null),null,rule));
        String url=path+event.id()+".ics";
        mvc.perform(dav("GET",url)).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("RRULE:FREQ=WEEKLY;INTERVAL=1;COUNT=3")));
        mvc.perform(dav("REPORT",path).content(query("<c:time-range start=\"20270412T000000Z\" end=\"20270413T000000Z\"/>")))
                .andExpect(status().isMultiStatus()).andExpect(xpath("count(//d:response)",NS).number(1.0));
        mvc.perform(dav("REPORT",path).content(query("<c:time-range start=\"20270426T000000Z\" end=\"20270427T000000Z\"/>")))
                .andExpect(status().isMultiStatus()).andExpect(xpath("count(//d:response)",NS).number(0.0));
        mvc.perform(dav("PROPFIND",path).header("Depth","1")).andExpect(status().isMultiStatus()).andExpect(xpath("count(//d:getetag)",NS).number(1.0));
        mvc.perform(dav("REPORT",path).content("<c:calendar-multiget xmlns:d=\"DAV:\" xmlns:c=\"urn:ietf:params:xml:ns:caldav\"><d:prop><d:getetag/><c:calendar-data/></d:prop><d:href>"+url+"</d:href><d:href>"+path+"missing.ics</d:href></c:calendar-multiget>"))
                .andExpect(status().isMultiStatus()).andExpect(xpath("count(//c:calendar-data)",NS).number(1.0))
                .andExpect(xpath("count(//d:response/d:status[text()='HTTP/1.1 404 Not Found'])",NS).number(1.0));
        events.deleteEvent(OWNER,event.id());
        mvc.perform(dav("GET",url)).andExpect(status().isNotFound());
    }
    @Test void viewersAreReadOnlyEditorsCanWriteAndRevokedMembersLoseAccess() throws Exception {
        var membership = new CalendarMembershipEntity(calendar,"dav-guest",CalendarRole.VIEWER,MembershipStatus.ACTIVE);
        memberships.saveAndFlush(membership);
        String guest=credential("dav-guest");
        mvc.perform(dav("PUT",path+"owner.ics").content(timed("Owner"))).andExpect(status().isCreated());
        String url=path+"owner.ics", tag=etag(url);
        mvc.perform(dav("GET",url).with(r -> { r.removeHeader("Authorization"); r.addHeader("Authorization",guest); return r; })).andExpect(status().isOk());
        mvc.perform(dav("PUT",url).with(r -> { r.removeHeader("Authorization"); r.addHeader("Authorization",guest); return r; }).header("If-Match",tag).content(timed("Forbidden"))).andExpect(status().isForbidden());
        mvc.perform(dav("DELETE",url).with(r -> { r.removeHeader("Authorization"); r.addHeader("Authorization",guest); return r; }).header("If-Match",tag)).andExpect(status().isForbidden());
        membership.setRole(CalendarRole.EDITOR); memberships.saveAndFlush(membership);
        mvc.perform(dav("PUT",url).with(r -> { r.removeHeader("Authorization"); r.addHeader("Authorization",guest); return r; }).header("If-Match",tag).content(timed("Editor"))).andExpect(status().isNoContent());
        membership.setDeletedAt(Instant.now()); memberships.saveAndFlush(membership);
        mvc.perform(dav("GET",url).with(r -> { r.removeHeader("Authorization"); r.addHeader("Authorization",guest); return r; })).andExpect(status().isForbidden());
        mvc.perform(dav("PROPFIND","/caldav/calendars/").with(r -> { r.removeHeader("Authorization"); r.addHeader("Authorization",guest); return r; }).header("Depth","1"))
                .andExpect(status().isMultiStatus()).andExpect(xpath("count(//c:calendar)",NS).number(0.0));
        calendar.setDeletedAt(Instant.now()); calendars.saveAndFlush(calendar);
        mvc.perform(dav("GET",url)).andExpect(status().isNotFound());
    }
    @Test void malformedAndUnsupportedRequestsNeverPersistEvents() throws Exception {
        mvc.perform(dav("PROPFIND",path).header("Depth","infinity")).andExpect(status().isForbidden());
        mvc.perform(dav("PROPFIND",path).header("Depth","0").content("<!DOCTYPE x [<!ENTITY x SYSTEM 'file:///never-read'>]><x>&x;</x>"))
                .andExpect(status().isBadRequest());
        mvc.perform(dav("REPORT",path).content(query("<c:prop-filter name=\"SUMMARY\"/>"))).andExpect(status().isForbidden());
        mvc.perform(dav("REPORT",path).content("<d:sync-collection xmlns:d=\"DAV:\"/>" )).andExpect(status().isForbidden());
        mvc.perform(dav("PUT",path+"invalid.ics").content("bad" )).andExpect(status().isUnprocessableEntity());
        mvc.perform(dav("PUT",path+"invalid.ics").content(timed("Unsupported").replace("END:VEVENT","EXDATE:20270406T100000Z\r\nEND:VEVENT"))).andExpect(status().isUnprocessableEntity());
        mvc.perform(dav("PUT",path+"invalid.ics").content(timed("No limit").replace("END:VEVENT","RRULE:FREQ=DAILY\r\nEND:VEVENT"))).andExpect(status().isUnprocessableEntity());
        mvc.perform(dav("PUT",path+"invalid.ics").content("x".repeat(262145))).andExpect(status().isPayloadTooLarge());
        mvc.perform(dav("PUT",path+"invalid.ics").contentType("application/json").content("{}" )).andExpect(status().isUnsupportedMediaType());
        mvc.perform(dav("PUT",path).content(timed("Collection"))).andExpect(status().isMethodNotAllowed());
        mvc.perform(dav("MKCALENDAR",path)).andExpect(status().isMethodNotAllowed());
        assertTrue(events.getEvents(OWNER,calendar.getId()).isEmpty());
    }
    @Test void nonGregorianDatesAreProjectedAndCannotBeSilentlyConvertedByPhoneWrites() throws Exception {
        var event=eventRepository.saveAndFlush(new EventEntity(calendar,OWNER,"Hijri date",true,null,CalendarSystem.HIJRI,new SourceDate(1445,5,1,null),null));
        String url=path+event.getId()+".ics";
        String data=mvc.perform(dav("GET",url)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(data.contains("DTSTART;VALUE=DATE:20231115"));
        mvc.perform(dav("PUT",url).header("If-Match",etag(url)).content(data.replace("20231115","20231116"))).andExpect(status().isForbidden());
        assertEquals(CalendarSystem.HIJRI,events.getEvent(OWNER,event.getId()).sourceSystem());
        assertEquals(1445,events.getEvent(OWNER,event.getId()).sourceStart().year());
        mvc.perform(dav("DELETE",url).header("If-Match",etag(url))).andExpect(status().isNoContent());
    }
    @Test void phoneAllDayAndSelectedWeekdayRulesPersistWithoutDateShifts() throws Exception {
        String data=ics("recurring-phone","Days","DTSTART;VALUE=DATE:20270405\r\nDTEND;VALUE=DATE:20270406\r\n","RRULE:FREQ=WEEKLY;BYDAY=MO,FR;COUNT=4\r\n");
        mvc.perform(dav("PUT",path+"days.ics").content(data)).andExpect(status().isCreated());
        var event=events.getEvents(OWNER,calendar.getId()).getFirst();
        assertTrue(event.allDay()); assertEquals(6,event.sourceEnd().day()); assertNull(event.timeZone());
        assertEquals(RecurrenceFrequency.SELECTED_DAYS,event.recurrence().frequency());
        assertEquals(4,event.recurrence().occurrenceCount());
        mvc.perform(dav("PUT",path+"other.ics").content(data)).andExpect(status().isForbidden());
        mvc.perform(dav("PUT",path+"days.ics").header("If-Match",etag(path+"days.ics")).content(data.replace("recurring-phone","new-uid"))).andExpect(status().isForbidden());
    }
}
