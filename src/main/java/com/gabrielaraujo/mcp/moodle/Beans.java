package com.gabrielaraujo.mcp.moodle;

import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.nio.file.Path;
import java.util.Optional;

public class Beans {

    /**
     * {@code moodle.home} e {@code moodle.keys-dir} só existem para testes; em produção são
     * {@code %USERPROFILE%} e {@code %LOCALAPPDATA%\moodle-mcp\chaves}.
     */
    @Produces
    @Singleton
    TokenStore tokenStore(@ConfigProperty(name = "moodle.home") Optional<String> home,
            @ConfigProperty(name = "moodle.keys-dir") Optional<String> pastaChaves) {
        if (home.isEmpty()) {
            return TokenStore.padrao();
        }
        Path h = Path.of(home.get());
        return pastaChaves.map(k -> new TokenStore(System::getenv, h, Path.of(k)))
                .orElseGet(() -> new TokenStore(System::getenv, h));
    }
}
