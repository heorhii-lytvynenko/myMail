package com.mymail.email.mappers;

import com.mymail.api.model.EmailResponse;
import com.mymail.email.entities.Email;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
public interface EmailMapper {
    EmailResponse toResponse(Email email);

    List<EmailResponse> toResponse(List<Email> emails);

    default OffsetDateTime toUtc(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }
}
