package com.manacommunity.api;

import com.manacommunity.common.exception.GlobalExceptionHandler;
import com.manacommunity.common.notification.NotificationClient;
import com.manacommunity.common.outbox.DomainEventOutboxRelay;
import com.manacommunity.common.outbox.DomainEventOutboxService;
import com.manacommunity.common.util.DistributedJobLockService;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication(scanBasePackages = {
        "com.manacommunity.api",
        "com.manacommunity.common.security"
})
@Import({DistributedJobLockService.class, GlobalExceptionHandler.class,
        NotificationClient.class, DomainEventOutboxService.class, DomainEventOutboxRelay.class})
@EnableScheduling // the outbox relay; the daily basket jobs have their own switch
@EntityScan(basePackages = {
        "com.manacommunity.api",
        "com.manacommunity.common.model",
        "com.manacommunity.common.user.model",
        "com.manacommunity.common.outbox"
})
@EnableJpaRepositories(basePackages = {
        "com.manacommunity.api",
        "com.manacommunity.common.repository",
        "com.manacommunity.common.user.repository",
        "com.manacommunity.common.outbox"
})
public class FoodApplication {

    public static void main(String[] args) {
        SpringApplication.run(FoodApplication.class, args);
    }
}
