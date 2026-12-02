package com.example.batch;

import javax.sql.DataSource;

import org.springframework.batch.core.Job;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.item.database.JdbcBatchItemWriter;
import org.springframework.batch.item.database.builder.JdbcBatchItemWriterBuilder;
import org.springframework.batch.item.file.FlatFileItemReader;
import org.springframework.batch.item.file.FlatFileParseException;
import org.springframework.batch.item.file.builder.FlatFileItemReaderBuilder;
import org.springframework.batch.item.file.transform.DelimitedLineTokenizer;
import org.springframework.batch.item.file.transform.FieldSet;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration
public class ImportOrdersJobConfig {

    public static final int CHUNK_SIZE = 3;
    public static final int SKIP_LIMIT = 10;

    @Bean
    Job importOrdersJob(JobRepository jobRepository, Step importOrdersStep, BatchSummaryListener summary) {
        return new JobBuilder("importOrdersJob", jobRepository)
                .listener(summary)
                .start(importOrdersStep)
                .build();
    }

    @Bean
    Step importOrdersStep(JobRepository jobRepository, PlatformTransactionManager tx,
                          FlatFileItemReader<OrderInput> reader, OrderProcessor processor,
                          JdbcBatchItemWriter<OrderRecord> writer,
                          RejectionRecorder rejections, AmountTracker amounts) {
        return new StepBuilder("importOrdersStep", jobRepository)
                .<OrderInput, OrderRecord>chunk(CHUNK_SIZE, tx)
                .reader(reader)
                .processor(processor)
                .writer(writer)
                .faultTolerant()
                .skipLimit(SKIP_LIMIT)
                .skip(RejectedOrderException.class)   // rejet métier
                .skip(FlatFileParseException.class)   // ligne CSV illisible
                // PAS de skip sur les exceptions d'écriture : une erreur technique doit faire échouer le step
                // (chunk annulé, reprise possible) plutôt que perdre des données silencieusement.
                .listener((org.springframework.batch.core.StepExecutionListener) rejections)
                .listener((org.springframework.batch.core.StepExecutionListener) amounts)
                .build();
    }

    /** Fichier fourni en paramètre de job : inputFile=file:/chemin/commandes.csv (ou classpath:input/commandes.csv). */
    @Bean
    @StepScope
    FlatFileItemReader<OrderInput> ordersReader(@Value("#{jobParameters['inputFile']}") String inputFile) {
        DelimitedLineTokenizer tokenizer = new DelimitedLineTokenizer();
        tokenizer.setNames("order_id", "customer_id", "amount", "status", "order_date");
        tokenizer.setStrict(true); // mauvais nombre de colonnes => IncorrectTokenCountException => PARSE_ERROR

        return new FlatFileItemReaderBuilder<OrderInput>()
                .name("ordersReader")                 // clé de sauvegarde de l'état pour la reprise
                .resource(new DefaultResourceLoader().getResource(inputFile))
                .linesToSkip(1)
                .lineMapper((line, lineNumber) -> {
                    FieldSet fs = tokenizer.tokenize(line);
                    return new OrderInput(lineNumber, line,
                            fs.readString("order_id"), fs.readString("customer_id"), fs.readString("amount"),
                            fs.readString("status"), fs.readString("order_date"));
                })
                .build();
    }

    /** Insertion batchée + idempotente : ON CONFLICT DO NOTHING en filet derrière la contrainte UNIQUE. */
    @Bean
    JdbcBatchItemWriter<OrderRecord> ordersWriter(DataSource dataSource) {
        return new JdbcBatchItemWriterBuilder<OrderRecord>()
                .dataSource(dataSource)
                .sql("""
                    INSERT INTO orders(order_id, customer_id, amount, status, order_date)
                    VALUES (:orderId, :customerId, :amount, :status, :orderDate)
                    ON CONFLICT (order_id) DO NOTHING""")
                .itemSqlParameterSourceProvider(o -> new MapSqlParameterSource()
                        .addValue("orderId", o.orderId())
                        .addValue("customerId", o.customerId())
                        .addValue("amount", o.amount())
                        .addValue("status", o.status())
                        .addValue("orderDate", java.sql.Date.valueOf(o.orderDate())))
                .assertUpdates(false) // 0 ligne affectée = conflit absorbé, pas une erreur
                .build();
    }
}
