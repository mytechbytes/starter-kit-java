package com.mytechbytes.starterkit.features.service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.features.dto.Choice;

/** What flags need to know of plans. Billing answers it. */
public interface TeamPlans {

    Optional<UUID> planOf(UUID teamId);

    /** The plans a flag can name. */
    List<Choice> plans();
}
