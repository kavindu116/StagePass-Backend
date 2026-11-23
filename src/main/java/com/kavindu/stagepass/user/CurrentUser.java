package com.kavindu.stagepass.user;

import com.kavindu.stagepass.common.exception.BusinessRuleException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * TEMPORARY stand-in for "the logged-in user" until JWT auth (Phase 5).
 * Everything that needs a user goes through here, so Phase 5 only changes THIS class
 * (it will read the id from the SecurityContext instead).
 */
@Component
@RequiredArgsConstructor
public class CurrentUser {

    private final UserRepository userRepository;

    @Value("${app.dev-user-email:customer@stagepass.dev}")
    private String devUserEmail;

    private volatile Long cachedId;

    public Long id() {
        Long id = cachedId;
        if (id == null) {
            id = userRepository.findByEmailIgnoreCase(devUserEmail)
                    .orElseThrow(() -> new BusinessRuleException("No user is signed in"))
                    .getId();
            cachedId = id;
        }
        return id;
    }
}
