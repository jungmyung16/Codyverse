package com.codyverse.server.question.controller;

import com.codyverse.server.question.service.DailyQuestionService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@RestController
public class DailyQuestionController {

    private final DailyQuestionService questions;

    public DailyQuestionController(DailyQuestionService questions) {
        this.questions = questions;
    }

    @GetMapping("/api/questions/today")
    TodayResponse today() {
        return new TodayResponse(questions.findToday()
                .map(q -> new Question(q.getId().toString(), q.getQuestionDate(), q.getBody()))
                .orElse(null));
    }

    record TodayResponse(Question question) {}

    record Question(String id, LocalDate questionDate, String body) {}
}
