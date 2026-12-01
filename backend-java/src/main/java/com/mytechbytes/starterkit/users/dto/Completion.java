package com.mytechbytes.starterkit.users.dto;

import java.util.List;

/** How much of a profile has been filled in. */
public record Completion(int percent, List<String> missing) {
}
