package com.example.batch;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class OrdersBatchApplication {
    public static void main(String[] args) {
        // Le code de sortie du process reflète l'ExitStatus du job (0 = COMPLETED).
        System.exit(SpringApplication.exit(SpringApplication.run(OrdersBatchApplication.class, args)));
    }
}
