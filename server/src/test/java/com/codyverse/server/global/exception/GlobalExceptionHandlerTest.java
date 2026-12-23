package com.codyverse.server.global.exception;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new TestController())
            .setControllerAdvice(handler)
            .build();

    @ParameterizedTest
    @CsvSource({
            "INVALID_REQUEST, 400",
            "INVALID_EQUIPMENT, 400",
            "SESSION_REQUIRED, 401",
            "FORBIDDEN, 403",
            "CSRF_INVALID, 403",
            "NOT_FOUND, 404",
            "QUESTION_CHANGED, 409",
            "ANSWER_ALREADY_EXISTS, 409",
            "INTERNAL_ERROR, 500"
    })
    void mapsBusinessErrorsToApiContract(ErrorCode code, int statusCode) throws Exception {
        ResultActions result = mvc.perform(get("/business/{code}", code));
        expectError(result, statusCode, code);
        if (code == ErrorCode.QUESTION_CHANGED) {
            result.andExpect(jsonPath("$.message").value("오늘의 질문이 바뀌었어요."));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{", "{}", "{\"name\":\"  \"}"})
    void rejectsEmptyMalformedOrInvalidBody(String body) throws Exception {
        expectError(mvc.perform(post("/items").contentType(MediaType.APPLICATION_JSON).content(body)),
                400, ErrorCode.INVALID_REQUEST);
    }

    @Test
    void rejectsMissingParameter() throws Exception {
        expectError(mvc.perform(get("/items")), 400, ErrorCode.INVALID_REQUEST);
    }

    @Test
    void rejectsWrongParameterType() throws Exception {
        expectError(mvc.perform(get("/items").param("id", "abc")), 400, ErrorCode.INVALID_REQUEST);
    }

    @Test
    void handlesUnknownPath() throws Exception {
        expectError(mvc.perform(get("/missing")), 404, ErrorCode.NOT_FOUND);
    }

    @Test
    void preservesAllowedMethods() throws Exception {
        ResultActions result = mvc.perform(post("/internal"));
        expectError(result, 405, ErrorCode.INVALID_REQUEST);
        result.andExpect(header().string(HttpHeaders.ALLOW, containsString("GET")));
    }

    @Test
    void preservesSupportedMediaTypes() throws Exception {
        ResultActions result = mvc.perform(post("/items").contentType(MediaType.TEXT_PLAIN).content("test"));
        expectError(result, 415, ErrorCode.INVALID_REQUEST);
        result.andExpect(header().string(HttpHeaders.ACCEPT, containsString("application/json")));
    }

    @Test
    void hidesExceptionDetails() throws Exception {
        ResultActions result = mvc.perform(get("/internal"));
        expectError(result, 500, ErrorCode.INTERNAL_ERROR);
        result.andExpect(content().string(not(containsString("private-detail"))))
                .andExpect(content().string(not(containsString("IllegalStateException"))));
    }

    @Test
    void leavesSecurityExceptionsToSpringSecurity() {
        for (RuntimeException error : new RuntimeException[]{
                new BadCredentialsException("invalid"), new AccessDeniedException("denied")}) {
            assertThatThrownBy(() -> handler.handleUnexpectedException(error)).isSameAs(error);
        }
    }

    private void expectError(ResultActions result, int statusCode, ErrorCode code) throws Exception {
        result.andExpect(status().is(statusCode))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$.code").value(code.name()))
                .andExpect(jsonPath("$.message").value(code.getMessage()));
    }

    record Item(@NotBlank String name) {
    }

    @RestController
    class TestController {

        @GetMapping("/business/{code}")
        public void business(@PathVariable("code") ErrorCode code) {
            throw new BusinessException(code);
        }

        @GetMapping("/items")
        public void find(@RequestParam("id") long id) {
        }

        @PostMapping(value = "/items", consumes = MediaType.APPLICATION_JSON_VALUE)
        public void create(@Valid @RequestBody Item item) {
        }

        @GetMapping("/internal")
        public void internal() {
            throw new IllegalStateException("private-detail");
        }
    }
}
