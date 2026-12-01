package com.mytechbytes.starterkit.common.error;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Map;

import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.common.web.BodyLimitFilter;
import com.mytechbytes.starterkit.common.web.RequestInfo;
import com.mytechbytes.starterkit.integration.report.ErrorReporter;
import com.mytechbytes.starterkit.integration.report.Fault;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** The one way failures are answered, so that every refusal has the same shape and nothing unexpected is told. */
@RestControllerAdvice
class ApiExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(ApiExceptionHandler.class);

    private final ErrorWriter errors;
    private final ErrorReporter reporter;

    ApiExceptionHandler(ErrorWriter errors, ErrorReporter reporter) {
        this.errors = errors;
        this.reporter = reporter;
    }

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ErrorBody> refused(ApiException refusal, HttpServletRequest request) {
        return errors.answer(refusal, request);
    }

    @ExceptionHandler({NoHandlerFoundException.class, NoResourceFoundException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ErrorBody> nothingHere(Exception e, HttpServletRequest request) {
        return errors.answer(ApiException.notFound(), request);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ErrorBody> wrongMethod(Exception e, HttpServletRequest request) {
        return errors.answer(ApiException.of(HttpStatus.METHOD_NOT_ALLOWED, ErrorCode.METHOD_NOT_ALLOWED,
                Message.METHOD_NOT_ALLOWED), request);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<ErrorBody> notJson(Exception e, HttpServletRequest request) {
        return errors.answer(ApiException.of(HttpStatus.UNSUPPORTED_MEDIA_TYPE, ErrorCode.BAD_REQUEST, Message.SEND_JSON),
                request);
    }

    /** An upload beyond the limit, noticed while its parts are read. Pictures are all that is uploaded. */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ErrorBody> tooBigToUpload(Exception e, HttpServletRequest request) {
        return errors.answer(ApiException.invalid(Map.of("picture", Message.PICTURE_SIZE), Message.PICTURE_SIZE),
                request);
    }

    @ExceptionHandler(MultipartException.class)
    ResponseEntity<ErrorBody> brokenUpload(Exception e, HttpServletRequest request) {
        return errors.answer(ApiException.badRequest(Message.UNREADABLE), request);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ErrorBody> unreadable(HttpMessageNotReadableException e, HttpServletRequest request) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof BodyLimitFilter.TooLarge) {
                return errors.answer(ApiException.of(HttpStatus.CONTENT_TOO_LARGE, ErrorCode.BAD_REQUEST, Message.TOO_LARGE),
                        request);
            }
        }
        return errors.answer(ApiException.badRequest(Message.UNREADABLE), request);
    }

    /** The caller left, or will take nothing we can give: no fault of ours, and nobody to answer. */
    @ExceptionHandler({AsyncRequestNotUsableException.class, HttpMediaTypeNotAcceptableException.class})
    void nobodyToAnswer() {
        // nothing to do
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ErrorBody> failed(Exception e, HttpServletRequest request) {
        var pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        var route = pattern == null ? "" : pattern.toString();
        LOG.atError().addKeyValue("route", route).setCause(e).log("request failed");
        var stack = new StringWriter();
        e.printStackTrace(new PrintWriter(stack));
        reporter.report(new Fault(Fault.Source.SERVER, e.getClass().getSimpleName(), String.valueOf(e.getMessage()),
                stack.toString(), route, RequestInfo.current().map(RequestInfo::requestId).orElse("")));
        return errors.answer(ApiException.of(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL_ERROR,
                Message.SOMETHING_WRONG), request);
    }
}
