package com.mymail.email.mappers;

import com.google.api.services.gmail.model.Message;
import com.google.api.services.gmail.model.MessagePart;
import com.google.api.services.gmail.model.MessagePartHeader;
import com.mymail.email.entities.Email;
import com.mymail.integration.google.entities.GoogleAccount;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;

class GmailEmailMappingTest {
    @Test void accountMetadataIsExcludedFromApiResponse() {
        Message message = new Message().setId("provider-id").setThreadId("thread-id")
                .setSnippet("Public preview").setInternalDate(1_000L)
                .setPayload(new MessagePart().setHeaders(List.of(new MessagePartHeader().setName("From").setValue("sender@example.com"))));
        Email internal = Mappers.getMapper(GmailMapper.class).toEmail(message, new GoogleAccount());
        assertEquals("provider-id", internal.getGoogleMessageId());
        var response = Mappers.getMapper(EmailMapper.class).toResponse(internal);
        assertEquals("sender@example.com", response.getFrom());
        assertEquals("Public preview", response.getSnippet());
        assertNull(response.getSubject());
        var json = JsonMapper.builder().build().readTree(JsonMapper.builder().build().writeValueAsString(response));
        assertFalse(json.has("googleAccount"));
        assertFalse(json.has("createdBy"));
    }

    @Test void missingProviderHeadersAndDateAreSafe() {
        var internal = Mappers.getMapper(GmailMapper.class).toEmail(new Message().setId("id").setThreadId("thread"), new GoogleAccount());
        var response = Mappers.getMapper(EmailMapper.class).toResponse(internal);
        assertNull(response.getFrom());
        assertNull(response.getReceivedAt());
    }
}
