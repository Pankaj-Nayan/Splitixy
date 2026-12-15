package com.splitixy;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class SplitixyWebApplication {

    public static void main(String[] args) {
        System.out.println("RUNNING THIS PROJECT");
        SpringApplication.run(SplitixyWebApplication.class, args);
    }
}
