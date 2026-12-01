package com.github.irybov.operation;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.PersistenceCreator;
import org.springframework.data.annotation.Transient;
import org.springframework.data.domain.Persistable;
import org.springframework.data.relational.core.mapping.Table;
import org.springframework.web.client.RestClientResponseException;

import jakarta.annotation.Nullable;
import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import lombok.Setter;
import lombok.ToString;
import lombok.EqualsAndHashCode.CacheStrategy;

@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(schema="bankdemo", name="operations_outbox")
@ToString
@EqualsAndHashCode(of = "id", cacheStrategy = CacheStrategy.NEVER)
public class OperationOutbox implements Persistable<UUID> {
	
//    private static final int MAX_ERROR_LENGTH = 500;
	
    @Id
    @NonNull
    private UUID id;
    @NonNull
    private String payload;
    @NonNull
    private Status status;
    private int attempts;
    @NonNull
    private Instant nextAttemptAt;
    @NonNull
    private Instant createdAt;
    @Nullable
    private String lastError;
    
    @Transient
    private boolean isNew = false;
    public enum Status { PENDING, SENT, FAILED }
    
    @PersistenceCreator
    public OperationOutbox(UUID id, String payload, Status status, 
    		int attempts, Instant nextAttemptAt, Instant createdAt, @Nullable String lastError) {
        this.id = id;
        this.payload = payload;
        this.status = status;
        this.attempts = attempts;
        this.nextAttemptAt = nextAttemptAt;
        this.createdAt = createdAt;
        this.lastError = lastError;
    }
    
    public static OperationOutbox pending(String payload) {
        OperationOutbox item = new OperationOutbox(
                UUID.randomUUID(),
                payload,
                Status.PENDING,
                0,
                Instant.now(),
                Instant.now(),
                null
            );
        item.isNew = true;
        return item;
    }
    
    public void markSent() {
        this.status = Status.SENT;
        this.lastError = null;
    }

    public void markFailed(Throwable ex) {
        this.status = Status.FAILED;
        this.lastError = formatError(ex);
    }

    public void scheduleRetry(Throwable ex) {
        int nextAttempt = this.attempts + 1;
        long backoffSeconds = Math.min(300, (long) (10 * Math.pow(2, nextAttempt - 1)));
        this.attempts = nextAttempt;
        this.nextAttemptAt = Instant.now().plusSeconds(backoffSeconds);
        this.lastError = formatError(ex);
    }
/*
    private static String formatError(Throwable ex) {
        String msg = ex.getClass().getSimpleName() + ": " + Objects.toString(ex.getMessage(), "");
        return msg.length() <= MAX_ERROR_LENGTH ? msg : msg.substring(0, MAX_ERROR_LENGTH);
    }
*/    
    private static String formatError(Throwable ex) {
        if (ex instanceof RestClientResponseException httpEx) {
            return "HTTP_" + httpEx.getStatusCode().value(); // e.g., "HTTP_422", "HTTP_503"
        }
        return ex.getClass().getSimpleName(); // e.g., "ResourceAccessException"
    }
}
