package com.example.batch;

import org.springframework.batch.core.ItemWriteListener;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.StepExecutionListener;
import org.springframework.batch.item.Chunk;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * Cumule le montant inséré dans l'ExecutionContext du step : persisté avec chaque chunk, donc cohérent après reprise.
 */
@Component
public class AmountTracker implements ItemWriteListener<OrderRecord>, StepExecutionListener {

    public static final String KEY = "totalAmount";
    private volatile StepExecution stepExecution;

    @Override
    public void beforeStep(StepExecution stepExecution) {
        this.stepExecution = stepExecution;
    }

    @Override
    public void afterWrite(Chunk<? extends OrderRecord> items) {
        BigDecimal sum = items.getItems().stream().map(OrderRecord::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        var ctx = stepExecution.getExecutionContext();
        ctx.putString(KEY, new BigDecimal(ctx.getString(KEY, "0")).add(sum).toPlainString());
    }
}
