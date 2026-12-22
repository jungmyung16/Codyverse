package com.codyverse.server.question.service;

import com.codyverse.server.question.entity.DailyQuestion;
import com.codyverse.server.question.repository.DailyQuestionRepository;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;

@Service
public class DailyQuestionService {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final DailyQuestionRepository questions;
    private final Clock clock;

    public DailyQuestionService(DailyQuestionRepository questions, Clock clock) {
        this.questions = questions;
        this.clock = clock;
    }

    public Optional<DailyQuestion> findToday() {
        LocalDate today = LocalDate.ofInstant(clock.instant(), SEOUL);
        return questions.findByQuestionDate(today);
    }
}
