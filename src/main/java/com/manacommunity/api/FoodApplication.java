package com.manacommunity.api;

import com.manacommunity.common.exception.GlobalExceptionHandler;
import com.manacommunity.common.util.DistributedJobLockService;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication(scanBasePackages = {
        "com.manacommunity.api",
        "com.manacommunity.common.security"
})
@Import({DistributedJobLockService.class, GlobalExceptionHandler.class})
@EntityScan(basePackages = {
        "com.manacommunity.api",
        "com.manacommunity.common.model",
        "com.manacommunity.common.user.model"
})
@EnableJpaRepositories(basePackages = {
        "com.manacommunity.api",
        "com.manacommunity.common.repository",
        "com.manacommunity.common.user.repository"
})
public class FoodApplication {

    public static void main(String[] args) {
        SpringApplication.run(FoodApplication.class, args);
    }
}
