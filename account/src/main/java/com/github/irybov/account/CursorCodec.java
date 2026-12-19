package com.github.irybov.account;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.data.domain.KeysetScrollPosition;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import lombok.RequiredArgsConstructor;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

//@Component
@RequiredArgsConstructor
public class CursorCodec {

    private final ObjectMapper objectMapper;

    public String encode(KeysetScrollPosition position)
    {
        if (position == null || position.isInitial()) {
            return null;
        }
        byte[] json = objectMapper.writeValueAsBytes(position.getKeys());
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json);
    }

    public KeysetScrollPosition decode(String cursor) {
    	
        if (cursor == null || cursor.isBlank()) {
            return ScrollPosition.keyset();
        }
        try {
            byte[] decoded = Base64.getUrlDecoder().decode(cursor);
            Map<String, Object> raw = objectMapper.readValue(decoded, new TypeReference<>() {});

            Map<String, Object> keys = new LinkedHashMap<>();
            if (raw.containsKey("createdAt")) {
                keys.put("createdAt", Timestamp.from(Instant.parse(raw.get("createdAt").toString())));
            }
            if (raw.containsKey("id")) {
                keys.put("id", ((Number) raw.get("id")).intValue());
            }
            return ScrollPosition.forward(keys);
        }
        catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid cursor");
        }
    }
}
