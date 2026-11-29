package com.bank.rag.domain;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "kb_document")
@Getter
@Setter
@NoArgsConstructor
public class KbDocument {

    @Id
    @Column(length = 64)
    private String id;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(length = 40)
    private String domain;

    @Column(name = "security_level", length = 20)
    private String securityLevel;

    @Column(name = "source_type", length = 20)
    private String sourceType;

    @Column(name = "source_path", length = 500)
    private String sourcePath;

    @Column(length = 40)
    private String version;

    @Column(name = "effective_date", length = 20)
    private String effectiveDate;

    @Column(length = 64)
    private String checksum;

    @Column(name = "chunk_count")
    private int chunkCount;

    @Column(length = 20)
    private String status;

    @Lob
    @Column(columnDefinition = "LONGTEXT")
    private String content;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
