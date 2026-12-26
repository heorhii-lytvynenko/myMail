package com.mymail.email.service;

import com.google.api.client.googleapis.batch.BatchRequest;
import com.google.api.client.googleapis.batch.json.JsonBatchCallback;
import com.google.api.client.googleapis.json.GoogleJsonError;
import com.google.api.client.http.HttpHeaders;
import com.google.api.services.gmail.Gmail;
import com.google.api.services.gmail.model.ListMessagesResponse;
import com.google.api.services.gmail.model.Message;
import com.mymail.api.model.GoogleEmailSyncDirection;
import com.mymail.api.model.SyncGoogleEmailsResponse;
import com.mymail.common.ApiException;
import com.mymail.email.entities.Email;
import com.mymail.email.mappers.GmailMapper;
import com.mymail.email.repository.EmailRepository;
import com.mymail.integration.google.entities.GoogleAccount;
import com.mymail.integration.google.factory.GmailClientFactory;
import com.mymail.integration.google.service.GoogleAccountService;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class GmailSyncService {
    static final int BATCH_SIZE = 20;
    static final int MAX_NEW_EMAILS_PER_SYNC = 100;
    private static final long IDS_PER_REQUEST = 100;

    private final GmailClientFactory gmailClientFactory;
    private final GmailMapper gmailMapper;
    private final GoogleAccountService googleAccountService;
    private final EmailRepository googleEmails;
    private final GoogleEmailStore store;

    public SyncGoogleEmailsResponse sync(Authentication authentication, GoogleEmailSyncDirection direction) {
        GoogleAccount account = googleAccountService.getByAuthentication(authentication);
        Gmail gmail = gmailClientFactory.create(account.getAccessToken());
        try {
            return direction == GoogleEmailSyncDirection.OLDER
                    ? syncOlder(authentication, account, gmail)
                    : syncNewest(authentication, account, gmail);
        } catch (IOException ex) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "GOOGLE_MAIL_UNAVAILABLE");
        }
    }

    private SyncGoogleEmailsResponse syncNewest(Authentication authentication, GoogleAccount account, Gmail gmail)
            throws IOException {
        Instant newestSaved = googleEmails.findNewestReceivedAt(account.getId());
        if (newestSaved == null) {
            return syncOlder(authentication, account, gmail);
        }

        List<String> oldestFirst = findUnsavedIds(gmail, account.getId(),
                "after:" + (newestSaved.getEpochSecond() - 1), Integer.MAX_VALUE).reversed();
        int savedCount = saveInBatches(authentication, account, gmail, first(oldestFirst, MAX_NEW_EMAILS_PER_SYNC));
        boolean hasOlder = !findUnsavedIds(gmail, account.getId(), olderThanSaved(account), 1).isEmpty();
        return new SyncGoogleEmailsResponse(savedCount, oldestFirst.size() > MAX_NEW_EMAILS_PER_SYNC, hasOlder);
    }

    private SyncGoogleEmailsResponse syncOlder(Authentication authentication, GoogleAccount account, Gmail gmail)
            throws IOException {
        List<String> ids = findUnsavedIds(gmail, account.getId(), olderThanSaved(account), BATCH_SIZE + 1);
        int savedCount = saveInBatches(authentication, account, gmail, first(ids, BATCH_SIZE));
        return new SyncGoogleEmailsResponse(savedCount, false, ids.size() > BATCH_SIZE);
    }

    private String olderThanSaved(GoogleAccount account) {
        Instant oldestSaved = googleEmails.findOldestReceivedAt(account.getId());
        return oldestSaved == null ? null : "before:" + (oldestSaved.getEpochSecond() + 1);
    }

    private List<String> findUnsavedIds(Gmail gmail, UUID accountId, String query, int enough) throws IOException {
        List<String> unsaved = new ArrayList<>();
        String pageToken = null;
        do {
            ListMessagesResponse page = gmail.users().messages()
                    .list("me")
                    .setLabelIds(List.of("INBOX"))
                    .setMaxResults(IDS_PER_REQUEST)
                    .setQ(query)
                    .setPageToken(pageToken)
                    .execute();
            if (page.getMessages() != null && !page.getMessages().isEmpty()) {
                List<String> ids = page.getMessages().stream().map(Message::getId).toList();
                Set<String> saved = googleEmails.findSavedMessageIds(accountId, ids);
                ids.stream().filter(id -> !saved.contains(id)).forEach(unsaved::add);
            }
            pageToken = page.getNextPageToken();
        } while (pageToken != null && unsaved.size() < enough);
        return unsaved;
    }

    private int saveInBatches(Authentication authentication, GoogleAccount account, Gmail gmail, List<String> ids)
            throws IOException {
        int savedCount = 0;
        for (int start = 0; start < ids.size(); start += BATCH_SIZE) {
            List<String> batch = ids.subList(start, Math.min(start + BATCH_SIZE, ids.size()));
            savedCount += store.saveNew(authentication, account, readAll(gmail, account, batch));
        }
        return savedCount;
    }

    private List<Email> readAll(Gmail gmail, GoogleAccount account, List<String> ids) throws IOException {
        List<Email> emails = new ArrayList<>();
        List<Integer> failures = new ArrayList<>();
        var callback = new JsonBatchCallback<Message>() {
            @Override
            public void onSuccess(Message message, HttpHeaders headers) {
                emails.add(gmailMapper.toEmail(message, account));
            }

            @Override
            public void onFailure(GoogleJsonError error, HttpHeaders headers) {
                if (error.getCode() != HttpStatus.NOT_FOUND.value()) failures.add(error.getCode());
            }
        };
        BatchRequest request = gmail.batch();
        for (String id : ids) {
            gmail.users().messages().get("me", id).setFormat("metadata").queue(request, callback);
        }
        request.execute();
        if (!failures.isEmpty()) throw new IOException("Gmail rejected part of a batch: " + failures);
        return emails;
    }

    private static List<String> first(List<String> ids, int count) {
        return ids.subList(0, Math.min(ids.size(), count));
    }
}
