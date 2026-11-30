package com.confApi;

import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class ConfApiApplication implements CommandLineRunner {

    public static void main(String[] args) {
        SpringApplication.run(ConfApiApplication.class, args);
    }

    @Bean
    @Profile("mobile-local")
    static BeanFactoryPostProcessor rejeitarPerfilRemovido() {
        return beanFactory -> {
            throw new IllegalStateException("O perfil mobile-local foi removido. Inicie uma nova execucao com -Dspring.profiles.active=local.");
        };
    }

    @Override
    public void run(String... args) throws Exception {

    }

}
