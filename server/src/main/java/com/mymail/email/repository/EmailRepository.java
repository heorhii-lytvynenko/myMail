package com.mymail.email.repository;

import com.mymail.email.entities.Email;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EmailRepository extends JpaRepository<Email, UUID> {
    Optional<Email> findByIdAndGoogleAccount_Id(UUID id, UUID accountId);

    List<Email> findByGoogleAccount_IdOrderByReceivedAtDescIdDesc(UUID accountId, Limit limit);

    @Query("""
            select e from Email e
            where e.googleAccount.id = :accountId and (e.receivedAt, e.id) < (:receivedAt, :id)
            order by e.receivedAt desc, e.id desc
            """)
    List<Email> findAfter(@Param("accountId") UUID accountId, @Param("receivedAt") Instant receivedAt,
                          @Param("id") UUID id, Limit limit);

    @Query("select e.googleMessageId from Email e where e.googleAccount.id = :accountId and e.googleMessageId in :messageIds")
    Set<String> findSavedMessageIds(@Param("accountId") UUID accountId,
                                    @Param("messageIds") Collection<String> messageIds);

    @Query("select max(e.receivedAt) from Email e where e.googleAccount.id = :accountId")
    Instant findNewestReceivedAt(@Param("accountId") UUID accountId);

    @Query("select min(e.receivedAt) from Email e where e.googleAccount.id = :accountId")
    Instant findOldestReceivedAt(@Param("accountId") UUID accountId);

    @Modifying(flushAutomatically = true)
    @Query("delete from Email e where e.googleAccount.id = :accountId")
    void deleteCachedEmails(@Param("accountId") UUID accountId);
}
