package com.example.batch;

import org.springframework.batch.core.SkipListener;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.StepExecutionListener;
import org.springframework.batch.item.file.FlatFileParseException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Trace chaque skip dans order_rejections.
 * Le JdbcTemplate utilise la même DataSource/transaction que le chunk : si le chunk est annulé,
 * les rejets de ce chunk le sont aussi et seront re-produits une seule fois à la reprise (pas de doublon).
 */
@Component
public class RejectionRecorder implements SkipListener<OrderInput, OrderRecord>, StepExecutionListener {

    private static final String INSERT = """
        INSERT INTO order_rejections(job_execution_id, line_number, order_id, raw_line, reason_code, reason_message)
        VALUES (?,?,?,?,?,?)""";

    private final JdbcTemplate jdbc;
    private volatile long jobExecutionId;

    public RejectionRecorder(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public void beforeStep(StepExecution stepExecution) {
        this.jobExecutionId = stepExecution.getJobExecutionId();
    }

    /** Erreur de lecture (ex. nombre de colonnes incorrect). */
    @Override
    public void onSkipInRead(Throwable t) {
        if (t instanceof FlatFileParseException e) {
            jdbc.update(INSERT, jobExecutionId, e.getLineNumber(), null, e.getInput(), "PARSE_ERROR", e.getCause() != null ? e.getCause().getMessage() : e.getMessage());
        } else {
            jdbc.update(INSERT, jobExecutionId, null, null, null, "READ_ERROR", String.valueOf(t.getMessage()));
        }
    }

    /** Rejet métier levé par le processor. */
    @Override
    public void onSkipInProcess(OrderInput item, Throwable t) {
        String code = (t instanceof RejectedOrderException r) ? r.code() : "PROCESS_ERROR";
        jdbc.update(INSERT, jobExecutionId, item.lineNumber(), item.orderId(), item.rawLine(), code, t.getMessage());
    }
    // onSkipInWrite volontairement non utilisé : les erreurs d'écriture ne sont pas skippables (voir README).
}
