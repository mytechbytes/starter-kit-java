package com.mytechbytes.starterkit.billing.service;

import java.util.UUID;

/** A team as billing sees it, held for the length of a change. */
record BillingTeam(UUID id, String name, boolean deleted, boolean archived, String ownerName, String ownerEmail) {
}
