package com.mytechbytes.starterkit.security.service;

import java.util.List;
import java.util.UUID;
import java.util.function.Function;

import com.mytechbytes.starterkit.common.list.ListQuery;
import com.mytechbytes.starterkit.users.service.PersonalData;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** What a copy of a person's data holds of their sessions and history. */
@Configuration(proxyBeanMethods = false)
class SecurityPersonalData {

    /** More than any history holds, within reason. */
    private static final ListQuery ALL = new ListQuery(1, 10_000, "at", true);

    private static PersonalData part(String section, Function<UUID, Object> read) {
        return new PersonalData() {
            @Override
            public String section() {
                return section;
            }

            @Override
            public Object of(UUID userId) {
                return read.apply(userId);
            }
        };
    }

    @Bean
    PersonalData sessionsData(SessionService sessions) {
        return part("sessions", id -> sessions.list(id, null));
    }

    @Bean
    PersonalData signInsData(SecurityHistory history) {
        return part("signIns", id -> history.logins(id, null, ALL).items());
    }

    @Bean
    PersonalData securityActivityData(SecurityHistory history) {
        return part("securityActivity", id -> history.events(id, ALL).items());
    }
}
