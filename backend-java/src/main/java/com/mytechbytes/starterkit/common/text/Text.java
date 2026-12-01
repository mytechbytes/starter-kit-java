package com.mytechbytes.starterkit.common.text;

import java.util.Map;

/**
 * A sentence with what is filled into it, not yet in any language. A filled value that is itself a Sentence is
 * translated. subject, where given, names whom the sentence is about and stands before it, as it is.
 */
public record Text(Sentence message, Map<String, Object> values, String subject) {

    public static Text of(Sentence message) {
        return new Text(message, Map.of(), null);
    }

    public static Text of(Sentence message, Map<String, Object> values) {
        return new Text(message, Map.copyOf(values), null);
    }

    public Text about(String name) {
        return new Text(message, values, name);
    }
}
