package com.mytechbytes.starterkit.onboarding.dto;

import java.util.List;

/**
 * What is left to do after joining: the steps that concern the one asking, and whether they have put the list away. A
 * step is done when the thing itself is done, worked out when asked.
 */
public record Checklist(List<Step> steps, boolean dismissed) {

    public record Step(String key, boolean done) {
    }
}
