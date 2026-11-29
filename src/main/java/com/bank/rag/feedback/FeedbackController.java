package com.bank.rag.feedback;

import java.util.List;
import java.util.Map;

import com.bank.rag.domain.Feedback;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/feedback")
@RequiredArgsConstructor
public class FeedbackController {

    private final FeedbackService feedbackService;

    @PostMapping
    public Feedback save(@Valid @RequestBody FeedbackRequest request) {
        return feedbackService.save(request);
    }

    @GetMapping("/stats")
    public Map<String, Object> stats() {
        return feedbackService.stats();
    }

    @GetMapping("/bad")
    public List<Map<String, Object>> badCases() {
        return feedbackService.badCases();
    }
}
