package com.codyverse.server.question.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDate;

@Entity
@Table(name = "daily_questions")
public class DailyQuestion {

    @Id
    private Long id;

    @Column(name = "question_date", nullable = false, unique = true)
    private LocalDate questionDate;

    @Column(nullable = false)
    private String body;

    protected DailyQuestion() {
    }

    public Long getId() {
        return id;
    }

    public LocalDate getQuestionDate() {
        return questionDate;
    }

    public String getBody() {
        return body;
    }
}
