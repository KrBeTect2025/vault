package com.vault.hello;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** The smallest possible endpoint: proves the app is up and answering HTTP. */
@RestController
public class HelloController {

    @GetMapping("/api/hello")
    public Map<String, String> hello() {
        return Map.of("app", "vault", "status", "ok");
    }
}
