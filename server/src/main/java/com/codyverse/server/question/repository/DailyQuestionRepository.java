package com.codyverse.server.question.repository;

import com.codyverse.server.question.entity.DailyQuestion;
import org.springframework.data.repository.Repository;

import java.time.LocalDate;
import java.util.Optional;

public interface DailyQuestionRepository extends Repository<DailyQuestion, Long> {
    Optional<DailyQuestion> findByQuestionDate(LocalDate questionDate);
}
