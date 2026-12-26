package com.mymail.email.controller;

import com.mymail.api.GoogleEmailsApi;
import com.mymail.api.model.GetGoogleEmailsResponse;
import com.mymail.api.model.GoogleEmailSyncDirection;
import com.mymail.api.model.SyncGoogleEmailsResponse;
import com.mymail.email.service.EmailService;
import com.mymail.email.service.GmailSyncService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

import org.springframework.http.ResponseEntity;
import org.springframework.http.CacheControl;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class EmailController implements GoogleEmailsApi {

    private final EmailService emailService;
    private final GmailSyncService gmailSyncService;

    @Override
    public ResponseEntity<GetGoogleEmailsResponse> getGmailEmails(
            UUID after,
            Integer size
    ) {
        Authentication authentication = SecurityContextHolder
                .getContext()
                .getAuthentication();

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(emailService.getEmails(authentication, after, size));
    }

    @Override
    public ResponseEntity<SyncGoogleEmailsResponse> syncGmailEmails(GoogleEmailSyncDirection direction) {
        Authentication authentication = SecurityContextHolder
                .getContext()
                .getAuthentication();

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(gmailSyncService.sync(authentication, direction));
    }
}
