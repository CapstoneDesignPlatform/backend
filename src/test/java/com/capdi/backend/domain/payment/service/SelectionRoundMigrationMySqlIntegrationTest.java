package com.capdi.backend.domain.payment.service;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import java.util.Map;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;

@Tag("mysql-integration")
@Testcontainers
class SelectionRoundMigrationMySqlIntegrationTest {
    @Container static final MySQLContainer<?> MYSQL=new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("selection_migration_test").withUsername("selection_test")
            .withPassword(UUID.randomUUID().toString()).withTmpFs(Map.of("/var/lib/mysql","rw"));

    @Test void upgradesExistingSelectionAndOrderWithoutChangingTheirStatuses() {
        var dataSource=new DriverManagerDataSource(MYSQL.getJdbcUrl(),MYSQL.getUsername(),MYSQL.getPassword());
        var jdbc=new JdbcTemplate(dataSource);
        Flyway.configure().dataSource(dataSource).target("26").load().migrate();
        jdbc.update("INSERT INTO users (id,user_type,name,email,phone,created_at,updated_at) VALUES " +
                "(1,'CLIENT','Client','client@example.test','01000000000',NOW(),NOW())," +
                "(2,'EXPERT','Expert','expert@example.test','01000000000',NOW(),NOW())");
        jdbc.update("INSERT INTO client_info (id,user_id,representative_name,contact,email) VALUES (1,1,'Client','01000000000','client@example.test')");
        jdbc.update("INSERT INTO expert_profiles (id,user_id,specialty,experience_years,selected_count) VALUES (1,2,'CONSTRUCTION',0,1)");
        jdbc.update("INSERT INTO announcement (id,user_id,client_info_id,announcement_code,industry,purpose,business_owner_type,job_type,capital,status,progress_step,created_at,updated_at) " +
                "VALUES (1,1,1,'LEGACY','CONSTRUCTION','REQUIRED_LICENSE','CORPORATION','LICENSE',1000,'CLOSED','STEP_3_EXPERT_SELECTION',NOW(),NOW())," +
                "(2,1,1,'UNSELECTED','CONSTRUCTION','REQUIRED_LICENSE','CORPORATION','LICENSE',1000,'ACTIVE','STEP_2_BID_CLOSED',NOW(),NOW())");
        jdbc.update("INSERT INTO bids (id,announcement_code,expert_user_id,bid_amount,final_amount,bid_start_date,status,submitted_at,created_at,updated_at) VALUES " +
                "(1,'LEGACY',2,1100,1000,CURRENT_DATE,'SELECTED',NOW(),NOW(),NOW())," +
                "(2,'LEGACY',2,1200,NULL,CURRENT_DATE,'REJECTED',NOW(),NOW(),NOW())");
        jdbc.update("INSERT INTO payments (id,order_id,bid_id,announcement_id,announcement_code,client_user_id,expert_profile_id,amount,currency,method," +
                "fee_policy_version,platform_fee_rate,expert_share_rate,status,created_at,updated_at) VALUES " +
                "(1,'legacy-order',1,1,'LEGACY',1,1,1000,'KRW','CARD','TEST',0.1,0.9,'CREATED',NOW(),NOW())");

        Flyway.configure().dataSource(dataSource).load().migrate();
        assertThat(jdbc.queryForObject("SELECT selection_round FROM announcement WHERE id=1",Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT selection_round FROM announcement WHERE id=2",Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT progress_step FROM announcement WHERE id=1",String.class)).isEqualTo("STEP_3_EXPERT_SELECTION");
        assertThat(jdbc.queryForObject("SELECT status FROM payments WHERE id=1",String.class)).isEqualTo("CREATED");
        assertThat(jdbc.queryForObject("SELECT selection_round FROM payments WHERE id=1",Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT rejected_selection_round FROM bids WHERE id=2",Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bid_selection_history WHERE announcement_id=1 AND bid_id=1 AND selection_round=1 AND cancelled_at IS NULL",Long.class)).isEqualTo(1);
        jdbc.update("UPDATE payments SET status='CANCELED' WHERE id=1");
        String insert="INSERT INTO payments (order_id,bid_id,announcement_id,announcement_code,client_user_id,expert_profile_id,amount,currency,method," +
                "fee_policy_version,platform_fee_rate,expert_share_rate,status,selection_round,created_at,updated_at) " +
                "VALUES (?,1,1,'LEGACY',1,1,2000,'KRW','CARD','TEST',0.1,0.9,'CREATED',?,NOW(),NOW())";
        jdbc.update(insert,"new-round-order",2);
        assertThatThrownBy(()->jdbc.update(insert,"duplicate-round-order",2))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payments WHERE bid_id=1",Long.class)).isEqualTo(2);
    }
}
