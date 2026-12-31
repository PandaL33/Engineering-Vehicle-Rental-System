package hk.evr.app;

import hk.evr.app.config.ApprovalSlaProperties;
import hk.evr.common.auth.JwtProperties;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/** 启动类。扫描根包 hk.evr 以纳入 common/infra 的组件。 */
@SpringBootApplication(scanBasePackages = "hk.evr")
@MapperScan("hk.evr.infra.mapper")
@EnableConfigurationProperties({JwtProperties.class, ApprovalSlaProperties.class})
@EnableTransactionManagement
@EnableScheduling
public class EvrApplication {

    public static void main(String[] args) {
        SpringApplication.run(EvrApplication.class, args);
    }
}
