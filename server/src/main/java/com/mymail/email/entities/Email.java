package com.mymail.email.entities;

import com.mymail.common.Modifable;
import com.mymail.integration.google.entities.GoogleAccount;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "emails")
@Getter
@Setter
@NoArgsConstructor
public class Email extends Modifable {
    // Application storage limits, not SMTP or provider guarantees. Never silently truncate imported data.
    public static final int MAX_GOOGLE_ID_LENGTH = 255;
    public static final int MAX_HEADER_LENGTH = 65_535;
    public static final int MAX_SNIPPET_LENGTH = 4_096;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "google_account_id", nullable = false)
    private GoogleAccount googleAccount;

    // Opaque provider IDs: do not assume a fixed hexadecimal width or convert them to UUIDs.
    @NotBlank
    @Size(max = MAX_GOOGLE_ID_LENGTH)
    @Column(name = "google_message_id", nullable = false)
    private String googleMessageId;

    @NotBlank
    @Size(max = MAX_GOOGLE_ID_LENGTH)
    @Column(name = "thread_id", nullable = false)
    private String threadId;

    // These are complete headers, which may include display names and multiple mailboxes.
    @Size(max = MAX_HEADER_LENGTH)
    @Column(name = "from_header", columnDefinition = "text")
    private String from;

    @Size(max = MAX_HEADER_LENGTH)
    @Column(name = "to_header", columnDefinition = "text")
    private String to;

    // Unfolded subjects are not limited to one physical RFC 5322 header line.
    @Size(max = MAX_HEADER_LENGTH)
    @Column(name = "subject", columnDefinition = "text")
    private String subject;

    @Size(max = MAX_SNIPPET_LENGTH)
    @Column(name = "snippet", length = MAX_SNIPPET_LENGTH)
    private String snippet;

    @NotNull
    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;
}
