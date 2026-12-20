package com.codyverse.server.global.config;

import com.codyverse.server.global.exception.ErrorCode;
import com.codyverse.server.global.response.ErrorResponse;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;

record SecurityErrorResponseWriter(ObjectMapper json) {

    void write(HttpServletResponse response, ErrorCode code) throws IOException {
        response.setStatus(code.getStatus().value());
        response.setContentType("application/json");
        json.writeValue(response.getOutputStream(), ErrorResponse.from(code));
    }
}
