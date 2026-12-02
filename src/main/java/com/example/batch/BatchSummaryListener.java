package com.example.batch;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobExecutionListener;
import org.springframework.batch.core.StepExecution;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Bilan de fin de traitement (logs). Les rejets sont cumulés sur toute l'instance de job (donc après reprise). */
@Component
public class BatchSummaryListener implements JobExecutionListener {

    private static final Logger log = LoggerFactory.getLogger(BatchSummaryListener.class);
    private final JdbcTemplate jdbc;

    public BatchSummaryListener(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public void afterJob(JobExecution je) {
        log.info("========== BILAN {} (execution #{}) : {} ==========",
                je.getJobInstance().getJobName(), je.getId(), je.getExitStatus().getExitCode());
        for (StepExecution s : je.getStepExecutions()) {
            log.info("Step {} [{}] (cette exécution) : lues={} filtrées={} skip(lecture/traitement)={} écrites={} commits={} rollbacks={}",
                    s.getStepName(), s.getStatus(), s.getReadCount(), s.getFilterCount(),
                    s.getSkipCount(), s.getWriteCount(), s.getCommitCount(), s.getRollbackCount());
            log.info("Montant total inséré (cumulé instance) : {}", s.getExecutionContext().getString(AmountTracker.KEY, "0"));
        }
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT r.reason_code, count(*) AS n FROM order_rejections r
            JOIN batch_job_execution e ON e.job_execution_id = r.job_execution_id
            WHERE e.job_instance_id = ? GROUP BY r.reason_code ORDER BY r.reason_code""",
            je.getJobInstance().getInstanceId());
        rows.forEach(r -> log.info("Rejet {} : {}", r.get("reason_code"), r.get("n")));
        jdbc.query("""
            SELECT line_number, order_id, reason_code, reason_message FROM order_rejections
            WHERE job_execution_id = ? ORDER BY line_number""",
            rs -> { log.info("  REJET ligne {} (order_id={}) : {} - {}", rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4)); },
            je.getId());
    }
}
