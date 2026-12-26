package com.mymail.email.mappers;

import com.google.api.services.gmail.model.Message;
import com.google.api.services.gmail.model.MessagePartHeader;
import com.mymail.email.entities.Email;
import com.mymail.integration.google.entities.GoogleAccount;
import java.time.Instant;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface GmailMapper {
    @Mapping(target = "googleAccount", source = "account")
    @Mapping(target = "googleMessageId", source = "message.id")
    @Mapping(target = "threadId", source = "message.threadId")
    @Mapping(target = "snippet", source = "message.snippet")
    @Mapping(target = "receivedAt", source = "message.internalDate")
    @Mapping(target = "from", expression = "java(header(message, \"From\"))")
    @Mapping(target = "to", expression = "java(header(message, \"To\"))")
    @Mapping(target = "subject", expression = "java(header(message, \"Subject\"))")
    Email toEmail(Message message, GoogleAccount account);

    default Instant toInstant(Long epochMillis) {
        return epochMillis == null ? null : Instant.ofEpochMilli(epochMillis);
    }

    default String header(Message message, String name) {
        if (message.getPayload() == null || message.getPayload().getHeaders() == null) return null;
        return message.getPayload().getHeaders().stream()
                .filter(header -> name.equalsIgnoreCase(header.getName()))
                .map(MessagePartHeader::getValue).findFirst().orElse(null);
    }
}
