package com.example.booksapi.config;

import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RequestCorrelationFilterTest {
    private final RequestCorrelationFilter filter = new RequestCorrelationFilter();

    @Test
    void preservesValidRequestIdAndLeavesSuccessfulResponseBodyUnchanged()
            throws ServletException, IOException {
        String requestId = "req-abc_123.45";
        String body = "{\"books\":[]}";

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(RequestCorrelationFilter.REQUEST_ID_HEADER, requestId);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (chainRequest, chainResponse) -> {
            assertEquals(requestId, chainRequest.getAttribute(RequestCorrelationFilter.REQUEST_ID_ATTRIBUTE));
            assertEquals(requestId, MDC.get(RequestCorrelationFilter.MDC_KEY));
            chainResponse.getWriter().write(body);
        });

        assertEquals(requestId, response.getHeader(RequestCorrelationFilter.REQUEST_ID_HEADER));
        assertEquals(body, response.getContentAsString());
        assertNull(MDC.get(RequestCorrelationFilter.MDC_KEY));
    }

    @Test
    void acceptsRequestIdAtTheMaximumLength() throws ServletException, IOException {
        String requestId = "a".repeat(64);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(RequestCorrelationFilter.REQUEST_ID_HEADER, requestId);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (chainRequest, chainResponse) -> {
            assertEquals(requestId, chainRequest.getAttribute(RequestCorrelationFilter.REQUEST_ID_ATTRIBUTE));
            chainResponse.getWriter().write("ok");
        });

        assertEquals(requestId, response.getHeader(RequestCorrelationFilter.REQUEST_ID_HEADER));
        assertEquals("ok", response.getContentAsString());
        assertNull(MDC.get(RequestCorrelationFilter.MDC_KEY));
    }

    @Test
    void generatesUuidWhenRequestIdIsMissing() throws ServletException, IOException {
        assertGeneratedRequestId(null);
    }

    @Test
    void replacesMalformedRequestIdWithUuid() throws ServletException, IOException {
        assertGeneratedRequestId("invalid/request-id");
    }

    @Test
    void replacesOversizedRequestIdWithUuid() throws ServletException, IOException {
        assertGeneratedRequestId("a".repeat(65));
    }

    @Test
    void clearsMdcWhenDownstreamFilterChainThrows() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(RequestCorrelationFilter.REQUEST_ID_HEADER, "request-123");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThrows(IOException.class, () -> filter.doFilter(request, response, (chainRequest, chainResponse) -> {
            assertEquals("request-123", MDC.get(RequestCorrelationFilter.MDC_KEY));
            throw new IOException("downstream failure");
        }));

        assertNull(MDC.get(RequestCorrelationFilter.MDC_KEY));
    }

    private void assertGeneratedRequestId(String incomingHeader) throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (incomingHeader != null) {
            request.addHeader(RequestCorrelationFilter.REQUEST_ID_HEADER, incomingHeader);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        String body = "{\"ok\":true}";

        filter.doFilter(request, response, (chainRequest, chainResponse) -> {
            String requestId = response.getHeader(RequestCorrelationFilter.REQUEST_ID_HEADER);
            assertNotNull(requestId);
            assertEquals(requestId, chainRequest.getAttribute(RequestCorrelationFilter.REQUEST_ID_ATTRIBUTE));
            assertEquals(requestId, MDC.get(RequestCorrelationFilter.MDC_KEY));
            chainResponse.getWriter().write(body);
        });

        String generatedId = response.getHeader(RequestCorrelationFilter.REQUEST_ID_HEADER);
        assertNotNull(generatedId);
        assertDoesNotThrow(() -> UUID.fromString(generatedId));
        if (incomingHeader != null) {
            assertNotEquals(incomingHeader, generatedId);
        }
        assertEquals(body, response.getContentAsString());
        assertNull(MDC.get(RequestCorrelationFilter.MDC_KEY));
    }
}
