package com.mytechbytes.starterkit.notifications.service;

import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.function.Function;

import com.mytechbytes.starterkit.notifications.repository.NotificationRepository;
import com.mytechbytes.starterkit.users.service.PersonalData;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** What a copy of a person's data holds of what they were told and chose to be told. */
@Configuration(proxyBeanMethods = false)
class NotificationPersonalData {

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
    PersonalData notificationsData(NotificationRepository notifications) {
        return part("notifications", id -> notifications.copyOf(id).stream().map(row -> {
            var out = new LinkedHashMap<String, Object>();
            out.put("title", row[0]);
            out.put("body", row[1]);
            out.put("category", row[2]);
            out.put("createdAt", row[3]);
            out.put("readAt", row[4]);
            out.put("archivedAt", row[5]);
            return out;
        }).toList());
    }

    @Bean
    PersonalData notificationChoicesData(NotificationRepository notifications) {
        return part("notificationChoices", id -> notifications.choicesOf(id).stream().map(row -> {
            var out = new LinkedHashMap<String, Object>();
            out.put("category", row[0]);
            out.put("channel", row[1]);
            out.put("enabled", row[2]);
            return out;
        }).toList());
    }
}
