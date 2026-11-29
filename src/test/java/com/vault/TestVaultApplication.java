package com.vault;

import org.springframework.boot.SpringApplication;

/** Runs the app against a throwaway Testcontainers database (no compose file needed). */
public class TestVaultApplication {

    public static void main(String[] args) {
        SpringApplication.from(VaultApplication::main).with(TestcontainersConfiguration.class).run(args);
    }
}
