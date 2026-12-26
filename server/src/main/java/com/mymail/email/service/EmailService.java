package com.mymail.email.service;

import com.mymail.api.model.GetGoogleEmailsResponse;
import com.mymail.common.ApiException;
import com.mymail.email.entities.Email;
import com.mymail.email.mappers.EmailMapper;
import com.mymail.email.repository.EmailRepository;
import com.mymail.integration.google.service.GoogleAccountService;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Limit;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class EmailService {
    private static final int MAX_SIZE = 100;

    private final GoogleAccountService googleAccountService;
    private final EmailRepository emails;
    private final EmailMapper mapper;

    @Transactional(readOnly = true)
    public GetGoogleEmailsResponse getEmails(Authentication authentication, UUID after, int requestedSize) {
        UUID accountId = googleAccountService.getCachedAccountByAuthentication(authentication).getId();
        int size = Math.min(requestedSize, MAX_SIZE);

        List<Email> found = find(accountId, after, Limit.of(size + 1));
        boolean hasMore = found.size() > size;
        List<Email> content = hasMore ? found.subList(0, size) : found;
        String nextCursor = hasMore ? content.getLast().getId().toString() : null;
        return new GetGoogleEmailsResponse(mapper.toResponse(content), nextCursor);
    }

    private List<Email> find(UUID accountId, UUID after, Limit limit) {
        if (after == null) {
            return emails.findByGoogleAccount_IdOrderByReceivedAtDescIdDesc(accountId, limit);
        }
        Email last = emails.findByIdAndGoogleAccount_Id(after, accountId)
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "INVALID_EMAIL_CURSOR"));
        return emails.findAfter(accountId, last.getReceivedAt(), last.getId(), limit);
    }
}
