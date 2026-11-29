package com.bank.rag.rtf;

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
@Table(name = "rtf_event_log")
@Getter
@Setter
@NoArgsConstructor
public class RtfEventLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private long mid;

    @Column(name = "db_name", length = 64)
    private String dbName;

    @Column(name = "table_name", length = 64)
    private String tableName;

    private long ts;

    @Column(length = 16)
    private String opt;

    @Lob
    @Column(name = "src_json", columnDefinition = "LONGTEXT")
    private String srcJson;

    @Lob
    @Column(name = "cur_json", columnDefinition = "LONGTEXT")
    private String curJson;

    private boolean applied;

    @Column(length = 500)
    private String message;

    @Column(name = "received_at")
    private LocalDateTime receivedAt;
}
