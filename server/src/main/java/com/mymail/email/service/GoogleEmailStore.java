package com.mymail.email.service;

import com.mymail.common.ApiException;
import com.mymail.email.entities.Email;
import com.mymail.email.repository.EmailRepository;
import com.mymail.integration.google.entities.GoogleAccount;
import com.mymail.integration.google.service.GoogleAccountService;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
public class GoogleEmailStore {
    private final GoogleAccountService googleAccountService;
    private final EmailRepository googleEmails;

    @Transactional
    public int saveNew(Authentication authentication, GoogleAccount syncedAccount, List<Email> emails) {
        if (emails.isEmpty()) return 0;

        GoogleAccount account = googleAccountService.lockCachedAccount(authentication);
        if (!account.getId().equals(syncedAccount.getId()) || !account.getEmail().equals(syncedAccount.getEmail())) {
            throw new ApiException(HttpStatus.CONFLICT, "GOOGLE_ACCOUNT_CHANGED");
        }

        Set<String> saved = googleEmails.findSavedMessageIds(account.getId(),
                emails.stream().map(Email::getGoogleMessageId).toList());
        List<Email> newEmails = emails.stream()
                .filter(email -> !saved.contains(email.getGoogleMessageId()))
                .toList();
        googleEmails.saveAll(newEmails);
        return newEmails.size();
    }
}
