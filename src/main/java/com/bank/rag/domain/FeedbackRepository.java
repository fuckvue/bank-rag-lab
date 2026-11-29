package com.bank.rag.domain;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface FeedbackRepository extends JpaRepository<Feedback, Long> {

    long countByRating(int rating);

    List<Feedback> findTop50ByOrderByCreatedAtDesc();

    List<Feedback> findByRatingOrderByCreatedAtDesc(int rating);
}
