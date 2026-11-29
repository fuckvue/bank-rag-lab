package com.bank.rag.rtf;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface RtfEventLogRepository extends JpaRepository<RtfEventLog, Long> {

    boolean existsByMidAndDbNameAndTableName(long mid, String dbName, String tableName);

    List<RtfEventLog> findTop20ByOrderByReceivedAtDesc();
}
