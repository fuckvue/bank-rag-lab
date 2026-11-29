package com.bank.rag.domain;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "eval_run")
@Getter
@Setter
@NoArgsConstructor
public class EvalRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "run_at")
    private LocalDateTime runAt;

    @Column(name = "case_count")
    private int caseCount;

    @Column(name = "recall_at_k")
    private double recallAtK;

    private double mrr;

    private double coverage;

    @Column(name = "avg_latency_ms")
    private double avgLatencyMs;

    @Lob
    @Column(name = "detail_json", columnDefinition = "LONGTEXT")
    private String detailJson;
}
