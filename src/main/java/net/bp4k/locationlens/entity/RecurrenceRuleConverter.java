package net.bp4k.locationlens.entity;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import net.bp4k.locationlens.dto.RecurrenceRuleDto;
import tools.jackson.databind.json.JsonMapper;

/** A nullable rule stored as JSON text without a second entity or table. */
@Converter
public class RecurrenceRuleConverter implements AttributeConverter<RecurrenceRuleDto, String> {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Override
    public String convertToDatabaseColumn(RecurrenceRuleDto rule) {
        return rule == null ? null : JSON.writeValueAsString(rule);
    }

    @Override
    public RecurrenceRuleDto convertToEntityAttribute(String value) {
        return value == null ? null : JSON.readValue(value, RecurrenceRuleDto.class);
    }
}
