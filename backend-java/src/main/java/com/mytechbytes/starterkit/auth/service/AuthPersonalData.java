package com.mytechbytes.starterkit.auth.service;

import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.function.Function;

import com.mytechbytes.starterkit.auth.repository.ConsentRepository;
import com.mytechbytes.starterkit.users.service.PersonalData;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** What a copy of a person's data holds of how they sign in and what they accepted. */
@Configuration(proxyBeanMethods = false)
class AuthPersonalData {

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
    PersonalData signInMethodsData(Identities identities) {
        return part("signInMethods", identities::list);
    }

    @Bean
    PersonalData passkeysData(PasskeyService passkeys) {
        return part("passkeys", id -> passkeys.listOf(id).stream().map(p -> {
            var out = new LinkedHashMap<String, Object>();
            out.put("name", p.name());
            out.put("synced", p.synced());
            out.put("addedAt", p.createdAt());
            out.put("lastUsedAt", p.lastUsedAt());
            return out;
        }).toList());
    }

    @Bean
    PersonalData consentsData(ConsentRepository consents) {
        return part("consents", id -> consents.of(id).stream().map(row -> {
            var out = new LinkedHashMap<String, Object>();
            out.put("document", row[0]);
            out.put("version", row[1]);
            out.put("acceptedAt", row[2]);
            return out;
        }).toList());
    }
}
