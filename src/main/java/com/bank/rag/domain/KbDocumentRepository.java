package com.bank.rag.domain;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface KbDocumentRepository extends JpaRepository<KbDocument, String> {

    List<KbDocument> findAllByOrderByUpdatedAtDesc();

    long countByStatus(String status);
}
