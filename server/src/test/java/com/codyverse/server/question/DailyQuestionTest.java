package com.codyverse.server.question;

import com.codyverse.server.auth.principal.CodyversePrincipal;
import com.codyverse.server.auth.session.LoginSessions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@Transactional
class DailyQuestionTest {

    private static final String TODAY = "/api/questions/today";
    private static final Instant MIDNIGHT = Instant.parse("2099-12-31T15:00:00Z");

    @MockitoBean
    private Clock clock;
    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mvc;
    private final MockHttpSession session = new MockHttpSession();

    @BeforeEach
    void login(@Autowired WebApplicationContext context, @Autowired FilterChainProxy security,
               @Autowired LoginSessions sessions) {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();
        when(clock.instant()).thenReturn(MIDNIGHT.minusSeconds(1));
        var user = new CodyversePrincipal(42, "항구");
        var auth = UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities());
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                new SecurityContextImpl(auth));
        sessions.start(session);
    }

    private Long register(String date, String body) {
        return jdbc.queryForObject("INSERT INTO daily_questions (question_date, body) VALUES (?, ?) RETURNING id",
                Long.class, LocalDate.parse(date), body);
    }

    @Test
    void changesAtSeoulMidnightAndPreservesPreviousQuestion() throws Exception {
        Long previous = register("2099-12-31", "올해 기억에 남는 일은?");
        Long next = register("2100-01-01", "새해 목표는?");
        mvc.perform(get(TODAY).session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.question.id").value(previous.toString()))
                .andExpect(jsonPath("$.question.questionDate").value("2099-12-31"))
                .andExpect(jsonPath("$.question.body").value("올해 기억에 남는 일은?"));

        when(clock.instant()).thenReturn(MIDNIGHT);
        mvc.perform(get(TODAY).session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.question.id").value(next.toString()))
                .andExpect(jsonPath("$.question.questionDate").value("2100-01-01"))
                .andExpect(jsonPath("$.question.body").value("새해 목표는?"));
        assertThat(jdbc.queryForObject("SELECT body FROM daily_questions WHERE id = ?", String.class, previous))
                .isEqualTo("올해 기억에 남는 일은?");
    }

    @Test
    void noQuestionReturnsExplicitNull() throws Exception {
        register("2099-12-31", "어제 질문");
        when(clock.instant()).thenReturn(MIDNIGHT);
        mvc.perform(get(TODAY).session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.question").hasJsonPath())
                .andExpect(jsonPath("$.question").value(nullValue()));
    }

    @Test
    void requiresAnActiveSession() throws Exception {
        mvc.perform(get(TODAY)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_REQUIRED"));
        when(clock.instant()).thenReturn(MIDNIGHT.plusSeconds(8 * 3600));
        mvc.perform(get(TODAY).session(session)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_REQUIRED"));
    }

    @Test
    void preventsDuplicateDates() {
        register("2099-12-31", "첫 질문");
        assertThatThrownBy(() -> register("2099-12-31", "중복 질문"))
                .isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void preventsDuplicateAnswersPerUserAndQuestion() {
        Long question = register("2099-12-31", "질문");
        Long user = jdbc.queryForObject("""
                INSERT INTO users (discord_user_id, display_name)
                VALUES ('daily-question-test', '테스트') RETURNING id
                """, Long.class);
        String insert = "INSERT INTO answers (question_id, user_id, body) VALUES (?, ?, ?)";
        jdbc.update(insert, question, user, "답변");
        assertThatThrownBy(() -> jdbc.update(insert, question, user, "중복 답변"))
                .isInstanceOf(DuplicateKeyException.class);
    }
}
