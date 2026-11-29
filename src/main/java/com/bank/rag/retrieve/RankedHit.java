package com.bank.rag.retrieve;

import java.util.List;

public record RankedHit(
        EsHit hit,
        double rrfScore,
        double rerankScore,
        int bm25Rank,
        int knnRank) {

    public String snippet(int maxLength) {
        String text = hit.content() == null ? "" : hit.content().replaceAll("\\s+", " ").trim();
        return text.length() <= maxLength ? text : text.substring(0, maxLength) + "…";
    }
}
