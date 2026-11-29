package com.bank.rag.eval;

import java.util.List;
import java.util.Map;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/eval")
@RequiredArgsConstructor
public class EvalController {

    private final EvalService evalService;

    @PostMapping("/run")
    public EvalReport run(@RequestParam(defaultValue = "0") int limit,
                          @RequestParam(defaultValue = "false") boolean useLlm) {
        return evalService.run(limit, useLlm);
    }

    @GetMapping("/runs")
    public List<Map<String, Object>> runs() {
        return evalService.history();
    }

    @GetMapping("/runs/{id}")
    public EvalRunDetail detail(@PathVariable Long id) {
        return evalService.detail(id);
    }

    @GetMapping("/golden")
    public List<GoldenCase> golden() {
        return evalService.golden();
    }
}
