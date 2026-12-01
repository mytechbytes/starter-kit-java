package com.mytechbytes.starterkit.audit.service;

import java.util.Map;

/** A module's actions in the record, in words: "published an announcement" for "announcement.published". */
public interface RecordedActions {

    Map<String, String> said();
}
