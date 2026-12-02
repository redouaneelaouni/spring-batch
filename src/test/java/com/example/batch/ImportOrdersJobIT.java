package com.example.batch;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.test.JobLauncherTestUtils;
import org.springframework.batch.test.JobRepositoryTestUtils;
import org.springframework.batch.test.context.SpringBatchTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(properties = "spring.batch.job.enabled=false")
@SpringBatchTest
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class ImportOrdersJobIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>("postgres:16");

    @Autowired JobLauncherTestUtils launcher;
    @Autowired JobRepositoryTestUtils repoUtils;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        repoUtils.removeJobExecutions();
        jdbc.execute("DROP TRIGGER IF EXISTS trg_fail ON orders");
        jdbc.execute("TRUNCATE orders, order_rejections RESTART IDENTITY");
    }

    private JobParameters params() {
        return new JobParametersBuilder()
                .addString("inputFile", "file:src/test/resources/input/commandes.csv")
                .addLong("run", System.nanoTime())
                .toJobParameters();
    }

    @Test
    void nominal_run_matches_expected_figures() throws Exception {
        JobExecution je = launcher.launchJob(params());
        StepExecution step = je.getStepExecutions().iterator().next();

        assertThat(je.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(count("orders")).isEqualTo(5);                 // insérées
        assertThat(count("order_rejections")).isEqualTo(4);       // rejetées
        assertThat(step.getFilterCount()).isEqualTo(2);           // filtrées (CANCELLED)
        assertThat(jdbc.queryForObject("SELECT SUM(amount) FROM orders", BigDecimal.class))
                .isEqualByComparingTo("1274.85");
        assertThat(step.getExecutionContext().getString("totalAmount")).isEqualTo("1274.85");
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM order_rejections WHERE reason_code='DUPLICATE_ORDER_ID' AND order_id='1001'",
                Integer.class)).isEqualTo(1);
    }

    @Test
    void restart_after_failure_does_not_duplicate_data() throws Exception {
        // Panne simulée à l'écriture du 2e chunk (commande 1006)
        jdbc.execute("""
            CREATE OR REPLACE FUNCTION fail_on_1006() RETURNS trigger AS $$
            BEGIN IF NEW.order_id = 1006 THEN RAISE EXCEPTION 'panne simulée'; END IF; RETURN NEW; END;
            $$ LANGUAGE plpgsql""");
        jdbc.execute("CREATE TRIGGER trg_fail BEFORE INSERT ON orders FOR EACH ROW EXECUTE FUNCTION fail_on_1006()");

        JobParameters same = params();
        JobExecution first = launcher.launchJob(same);
        assertThat(first.getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(count("orders")).isEqualTo(2);   // chunk 1 commité (1001, 1002), chunk 2 annulé

        jdbc.execute("DROP TRIGGER trg_fail ON orders");

        JobExecution second = launcher.launchJob(same);   // mêmes paramètres => reprise de la même instance
        assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(count("orders")).isEqualTo(5);
        assertThat(count("order_rejections")).isEqualTo(4);   // pas de rejet dupliqué
        assertThat(jdbc.queryForObject("SELECT count(DISTINCT order_id) FROM orders", Integer.class)).isEqualTo(5);
        assertThat(second.getStepExecutions().iterator().next().getExecutionContext().getString("totalAmount"))
                .isEqualTo("1274.85");
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }
}
