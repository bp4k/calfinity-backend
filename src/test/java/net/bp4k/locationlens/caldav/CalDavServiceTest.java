package net.bp4k.locationlens.caldav;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import net.bp4k.locationlens.dto.*;
import net.bp4k.locationlens.entity.EventEntity;
import net.bp4k.locationlens.enums.CalendarSystem;
import net.bp4k.locationlens.repository.EventRepository;
import net.bp4k.locationlens.service.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;

class CalDavServiceTest {
    @ParameterizedTest @EnumSource(value=CalendarSystem.class,names={"HIJRI","MALAYALAM"})
    void mobileMetadataEditsKeepTheOriginalCalendarAndSourceDates(CalendarSystem system) {
        var store=mock(CalDavStore.class); var events=mock(EventService.class);
        var repository=mock(EventRepository.class); var permissions=mock(CalendarPermissionService.class);
        var occurrences=mock(EventOccurrenceSource.class); var entity=mock(EventEntity.class);
        var source=new SourceDateDto(system==CalendarSystem.HIJRI ? 1445 : 1199,5,1,null);
        var original=new EventResponse("id","calendar","Original",null,null,true,null,system,source,null,null,4);
        when(events.getEvents("user","calendar")).thenReturn(List.of(original));
        when(repository.findById("id")).thenReturn(Optional.of(entity)); when(entity.getUpdatedAt()).thenReturn(Instant.EPOCH);
        when(store.objects("calendar")).thenReturn(List.of());
        when(occurrences.findOccurrences("calendar",Instant.MIN,Instant.MAX)).thenReturn(List.of(
                new EventOccurrenceResponse("id","calendar","Original",null,null,Instant.parse("2023-11-15T00:00:00Z"),Instant.parse("2023-11-16T00:00:00Z"),true,system,source)));
        when(events.updateEvent(eq("user"),eq("id"),any())).thenReturn(original);
        var service=new CalDavService(store,events,repository,permissions,occurrences);
        var resource=service.resources("user","calendar").getFirst();
        service.put("user","calendar",resource.name(),resource.data().replace("SUMMARY:Original","SUMMARY:Phone edit"),resource.etag(),null);
        var request=ArgumentCaptor.forClass(UpdateEventRequest.class);
        verify(events).updateEvent(eq("user"),eq("id"),request.capture());
        assertEquals(system,request.getValue().sourceSystem()); assertEquals(source,request.getValue().sourceStart());
        assertNull(request.getValue().sourceEnd()); assertEquals(4L,request.getValue().version());
        assertEquals("Phone edit",request.getValue().title());
        verify(events,never()).createEvent(any(),any());
    }

    @ParameterizedTest @org.junit.jupiter.params.provider.CsvSource({
        "HIJRI,MONTHLY", "MALAYALAM,MONTHLY", "HIJRI,YEARLY", "MALAYALAM,YEARLY"})
    void sourceSeriesUsesExplicitConvertedDatesInsteadOfAGregorianRule(CalendarSystem system, net.bp4k.locationlens.enums.RecurrenceFrequency frequency) {
        var store=mock(CalDavStore.class); var events=mock(EventService.class);
        var repository=mock(EventRepository.class); var permissions=mock(CalendarPermissionService.class);
        var occurrences=mock(EventOccurrenceSource.class); var entity=mock(EventEntity.class);
        var source=new SourceDateDto(system==CalendarSystem.HIJRI ? 1445 : 1202,1,1,null);
        var rule=new RecurrenceRuleDto(frequency,1,null,2,null);
        var original=new EventResponse("id","calendar","Series",null,null,true,null,system,source,null,rule,1);
        when(events.getEvents("user","calendar")).thenReturn(List.of(original));
        when(repository.findById("id")).thenReturn(Optional.of(entity)); when(entity.getUpdatedAt()).thenReturn(Instant.EPOCH);
        when(store.objects("calendar")).thenReturn(List.of());
        when(occurrences.findOccurrences("calendar",Instant.MIN,Instant.MAX)).thenReturn(List.of(
                new EventOccurrenceResponse("id","calendar","Series",null,null,Instant.parse("2026-08-18T00:00:00Z"),Instant.parse("2026-08-19T00:00:00Z"),true,system,source,true),
                new EventOccurrenceResponse("id","calendar","Series",null,null,Instant.parse("2026-09-18T00:00:00Z"),Instant.parse("2026-09-19T00:00:00Z"),true,system,new SourceDateDto(source.year(),2,1,null),true)));
        var service=new CalDavService(store,events,repository,permissions,occurrences);
        var resource=service.resources("user","calendar").getFirst();
        assertTrue(resource.data().contains("DTSTART;VALUE=DATE:20260818"));
        assertTrue(resource.data().contains("RDATE;VALUE=DATE:20260918"));
        assertFalse(resource.data().contains("RRULE"));
        var error=assertThrows(org.springframework.web.server.ResponseStatusException.class, () ->
                service.put("user","calendar",resource.name(),resource.data().replace("SUMMARY:Series","SUMMARY:Phone"),resource.etag(),null));
        assertEquals(422,error.getStatusCode().value());
        verify(events,never()).updateEvent(any(),any(),any());
    }
}
