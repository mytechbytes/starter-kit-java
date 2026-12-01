package com.mytechbytes.starterkit.common.web;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/** Bounds how much is read from a request: 1 MB, or what the address says with {@link MaxBody}. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 40)
public class BodyLimitFilter extends OncePerRequestFilter implements HandlerInterceptor {

    public static final int USUAL = 1 << 20;
    private static final String LIMIT = BodyLimitFilter.class.getName() + ".limit";

    /** Thrown while the body is read, once it has proved too large. */
    public static final class TooLarge extends IOException {
        TooLarge() {
            super("the request body is too large");
        }
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        chain.doFilter(new Limited(request), response);
    }

    /** Runs before the body is read, when the address is known. */
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (handler instanceof HandlerMethod method) {
            var annotation = method.getMethodAnnotation(MaxBody.class);
            if (annotation != null) {
                request.setAttribute(LIMIT, annotation.value());
            }
        }
        return true;
    }

    private static final class Limited extends HttpServletRequestWrapper {
        private ServletInputStream stream;

        Limited(HttpServletRequest request) {
            super(request);
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            if (stream == null) {
                stream = new Counted(super.getInputStream(), this);
            }
            return stream;
        }

        @Override
        public BufferedReader getReader() throws IOException {
            return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
        }
    }

    private static final class Counted extends ServletInputStream {
        private final ServletInputStream in;
        private final HttpServletRequest request;
        private long read;

        Counted(ServletInputStream in, HttpServletRequest request) {
            this.in = in;
            this.request = request;
        }

        private void count(int more) throws TooLarge {
            read += more;
            var limit = request.getAttribute(LIMIT) instanceof Integer own ? own : USUAL;
            if (read > limit) {
                throw new TooLarge();
            }
        }

        @Override
        public int read() throws IOException {
            var b = in.read();
            if (b >= 0) {
                count(1);
            }
            return b;
        }

        @Override
        public int read(byte[] into, int offset, int length) throws IOException {
            var n = in.read(into, offset, length);
            if (n > 0) {
                count(n);
            }
            return n;
        }

        @Override
        public boolean isFinished() {
            return in.isFinished();
        }

        @Override
        public boolean isReady() {
            return in.isReady();
        }

        @Override
        public void setReadListener(ReadListener listener) {
            in.setReadListener(listener);
        }
    }
}
