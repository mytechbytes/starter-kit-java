package com.mytechbytes.starterkit.common.error;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

import com.mytechbytes.starterkit.common.text.Translator;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Turns a refusal into its answer, in the caller's language, for controllers and filters alike. */
@Component
public class ErrorWriter {

    private final Translator translator;
    private final JsonMapper json;

    ErrorWriter(Translator translator, JsonMapper json) {
        this.translator = translator;
        this.json = json;
    }

    public ResponseEntity<ErrorBody> answer(ApiException refusal, HttpServletRequest request) {
        var language = translator.choose(request.getHeader(HttpHeaders.ACCEPT_LANGUAGE));
        Map<String, String> fields = null;
        if (refusal.fields() != null) {
            fields = new LinkedHashMap<>();
            for (var field : refusal.fields().entrySet()) {
                fields.put(field.getKey(), translator.say(language, field.getValue()));
            }
        }
        var response = ResponseEntity.status(refusal.status()).contentType(MediaType.APPLICATION_JSON);
        if (refusal.retryAfter() != null) {
            response.header(HttpHeaders.RETRY_AFTER, String.valueOf((long) Math.ceil(refusal.retryAfter().toMillis() / 1000.0)));
        }
        return response.body(new ErrorBody(
                new ErrorBody.Detail(refusal.code().wire(), translator.say(language, refusal.text()), fields)));
    }

    /** For filters, which answer without a controller. */
    public void write(ApiException refusal, HttpServletRequest request, HttpServletResponse response) throws IOException {
        var answer = answer(refusal, request);
        response.setStatus(answer.getStatusCode().value());
        answer.getHeaders().forEach((name, values) -> values.forEach(value -> response.addHeader(name, value)));
        json.writeValue(response.getOutputStream(), answer.getBody());
    }
}
