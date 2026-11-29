package com.bank.rag.admin;

import java.util.Map;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {

    private final StatsService statsService;
    private final DataQualityService dataQualityService;

    @GetMapping("/stats")
    public Map<String, Object> stats() {
        return statsService.stats();
    }

    @GetMapping("/data-quality")
    public Map<String, Object> dataQuality() {
        return dataQualityService.report();
    }
}
