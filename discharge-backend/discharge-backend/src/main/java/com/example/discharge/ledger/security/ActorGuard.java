package com.example.discharge.ledger.security;

import com.example.discharge.ledger.domain.ActorRole;
import com.example.discharge.ledger.web.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * DEVELOPMENT-ONLY identification and role enforcement for /api/v2.
 *
 * The caller states who it is with X-Actor-Id and X-Actor-Role headers. This is NOT authentication:
 * anyone who can reach the server can claim any role. It is acceptable only because the server
 * binds to localhost (see LocalOnlyFilter) and is replaced by real authentication in Module 6.
 * Role checks themselves are real and tested.
 */
@Component
public class ActorGuard {

    public static final String ID_HEADER = "X-Actor-Id";
    public static final String ROLE_HEADER = "X-Actor-Role";

    private static final Pattern ID_PATTERN = Pattern.compile("^[A-Za-z0-9_.@-]{1,64}$");

    private final boolean devHeadersEnabled;

    public ActorGuard(@Value("${app.security.dev-actor-headers:true}") boolean devHeadersEnabled) {
        this.devHeadersEnabled = devHeadersEnabled;
    }

    /**
     * @param allowed roles permitted for this operation (SYSTEM can never be requested via headers)
     * @throws ApiException 401 if identification is missing/invalid, 403 if the role is not allowed
     */
    public Actor require(HttpServletRequest request, ActorRole... allowed) {
        if (!devHeadersEnabled) {
            throw ApiException.unavailable("AUTH_NOT_CONFIGURED",
                    "Authentication is not configured; ledger API is disabled.");
        }
        String id = request.getHeader(ID_HEADER);
        String roleText = request.getHeader(ROLE_HEADER);
        if (id == null || id.isBlank() || roleText == null || roleText.isBlank()) {
            throw ApiException.unauthorized("Missing " + ID_HEADER + " / " + ROLE_HEADER + " headers.");
        }
        id = id.trim();
        if (!ID_PATTERN.matcher(id).matches()) {
            throw ApiException.unauthorized("Invalid " + ID_HEADER + ".");
        }
        ActorRole role;
        try {
            role = ActorRole.valueOf(roleText.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw ApiException.unauthorized("Invalid " + ROLE_HEADER + ".");
        }
        if (role == ActorRole.SYSTEM) {
            throw ApiException.unauthorized("Role SYSTEM cannot be used by API callers.");
        }
        if (!Arrays.asList(allowed).contains(role)) {
            throw ApiException.forbidden("Role " + role + " is not permitted to perform this action.");
        }
        return new Actor(id, role);
    }
}
