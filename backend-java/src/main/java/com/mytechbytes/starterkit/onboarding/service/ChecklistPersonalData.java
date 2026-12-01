package com.mytechbytes.starterkit.onboarding.service;

import java.util.LinkedHashMap;
import java.util.UUID;

import com.mytechbytes.starterkit.common.list.NativePage;
import com.mytechbytes.starterkit.onboarding.repository.ChecklistStore;
import com.mytechbytes.starterkit.users.service.PersonalData;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** What a copy of a person's data holds of the lists they put away. */
@Component
class ChecklistPersonalData implements PersonalData {

    private final ChecklistStore store;

    ChecklistPersonalData(ChecklistStore store) {
        this.store = store;
    }

    @Override
    public String section() {
        return "hiddenChecklists";
    }

    @Override
    @Transactional(readOnly = true)
    public Object of(UUID userId) {
        return store.dismissals(userId).stream().map(row -> {
            var out = new LinkedHashMap<String, Object>();
            out.put("teamId", row[0]);
            out.put("hiddenAt", NativePage.moment(row[1]));
            return out;
        }).toList();
    }
}
