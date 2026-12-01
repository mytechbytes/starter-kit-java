package com.mytechbytes.starterkit.common.error;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.common.text.Sentence;
import com.mytechbytes.starterkit.common.text.Text;
import org.springframework.http.HttpStatus;

/** A refusal that is safe to show to the caller. Services throw it; it is answered in the caller's language. */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final ErrorCode code;
    private final transient Text text;
    private final transient Map<String, Text> fields;
    private final Duration retryAfter;

    public ApiException(HttpStatus status, ErrorCode code, Text text, Map<String, Text> fields, Duration retryAfter) {
        super(text.message().english(), null, false, false); // a refusal is an answer, not a fault: no stack trace
        this.status = status;
        this.code = code;
        this.text = text;
        this.fields = fields == null ? null : new LinkedHashMap<>(fields);
        this.retryAfter = retryAfter;
    }

    public static ApiException of(HttpStatus status, ErrorCode code, Sentence message) {
        return new ApiException(status, code, Text.of(message), null, null);
    }

    /** A refusal whose status follows from its code, for services, which know nothing of HTTP. */
    public static ApiException of(ErrorCode code, Sentence message) {
        return of(code.status(), code, message);
    }

    /** {@link #of(ErrorCode, Sentence)} with something filled into the sentence. */
    public static ApiException of(ErrorCode code, Sentence message, Map<String, Object> values) {
        return new ApiException(code.status(), code, Text.of(message, values), null, null);
    }

    /** {@link #of(ErrorCode, Sentence)} about one input. */
    public static ApiException field(ErrorCode code, String name, Sentence message) {
        return field(code.status(), code, name, message);
    }

    /** Refuses a request that cannot be understood. */
    public static ApiException badRequest(Sentence message) {
        return of(HttpStatus.BAD_REQUEST, ErrorCode.BAD_REQUEST, message);
    }

    /** Refuses one input, which the sentence is about. */
    public static ApiException invalid(Map<String, ? extends Sentence> problems, Sentence said) {
        var fields = new LinkedHashMap<String, Text>();
        problems.forEach((name, message) -> fields.put(name, Text.of(message)));
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, ErrorCode.VALIDATION_FAILED, Text.of(said), fields,
                null);
    }

    /** Refuses one input with a sentence that has something filled into it. */
    public static ApiException field(String name, Sentence message, Map<String, Object> values) {
        var text = Text.of(message, values);
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, ErrorCode.VALIDATION_FAILED, text, Map.of(name, text),
                null);
    }

    /** Refuses one input with a status and code of its own. */
    public static ApiException field(HttpStatus status, ErrorCode code, String name, Sentence message) {
        return new ApiException(status, code, Text.of(message), Map.of(name, Text.of(message)), null);
    }

    /** The same refusal, saying whom it is about. */
    public ApiException about(String name) {
        return new ApiException(status, code, text.about(name), fields, retryAfter);
    }

    /** The same refusal under another code. */
    public ApiException recoded(ErrorCode other) {
        return new ApiException(status, other, text, fields, retryAfter);
    }

    /** Refuses inputs, each named with what is wrong with it. */
    public static ApiException invalid(Map<String, ? extends Sentence> problems) {
        var fields = new LinkedHashMap<String, Text>();
        problems.forEach((name, message) -> fields.put(name, Text.of(message)));
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, ErrorCode.VALIDATION_FAILED,
                Text.of(Message.CHECK_FIELDS), fields, null);
    }

    /** Refuses inputs, each named with a sentence that may have something filled into it. */
    public static ApiException invalidInputs(Map<String, Text> problems) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, ErrorCode.VALIDATION_FAILED,
                Text.of(Message.CHECK_FIELDS), problems, null);
    }

    /** Refuses someone who is not signed in. */
    /** Another's service, which this needed, did not do its part. */
    public static ApiException providerAway(Sentence message) {
        return of(HttpStatus.BAD_GATEWAY, ErrorCode.PROVIDER_UNAVAILABLE, message);
    }

    /** A limit reached that lifts by itself after {@code wait}. */
    public static ApiException limitReached(ErrorCode code, Sentence message, Duration wait) {
        return new ApiException(code.status(), code, Text.of(message), null, wait);
    }

    public static ApiException unauthorized() {
        return of(HttpStatus.UNAUTHORIZED, ErrorCode.UNAUTHORIZED, Message.SIGN_IN);
    }

    /** Refuses someone signed in who may not do this. */
    public static ApiException forbidden() {
        return of(HttpStatus.FORBIDDEN, ErrorCode.FORBIDDEN, Message.FORBIDDEN);
    }

    /** Says there is nothing here, also for what the caller may not know exists. */
    public static ApiException notFound() {
        return of(HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND, Message.NOTHING_HERE);
    }

    /** Refuses someone who has tried too often, saying how long to wait. */
    public static ApiException tooMany(Duration wait) {
        var n = (long) Math.ceil(wait.toMillis() / 1000.0);
        var one = Message.SECOND;
        var several = Message.SECONDS;
        if (n > 90) {
            n = (long) Math.ceil(wait.toMillis() / 60_000.0);
            one = Message.MINUTE;
            several = Message.MINUTES;
        }
        n = Math.max(n, 1);
        var text = Text.of(Message.TOO_MANY, Map.of("n", n, "unit", n == 1 ? one : several));
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, ErrorCode.RATE_LIMITED, text, null, wait);
    }

    public HttpStatus status() {
        return status;
    }

    public ErrorCode code() {
        return code;
    }

    public Text text() {
        return text;
    }

    /** null unless inputs are named. */
    public Map<String, Text> fields() {
        return fields;
    }

    /** null unless the caller is told to wait. */
    public Duration retryAfter() {
        return retryAfter;
    }
}
