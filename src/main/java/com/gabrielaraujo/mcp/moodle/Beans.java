package com.gabrielaraujo.mcp.moodle;

import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.nio.file.Path;
import java.util.Optional;

public class Beans {

    /** {@code moodle.home} só existe para testes; em produção é o perfil do usuário. */
    @Produces
    @Singleton
    TokenStore tokenStore(@ConfigProperty(name = "moodle.home") Optional<String> home) {
        return home.map(h -> new TokenStore(System::getenv, Path.of(h))).orElseGet(TokenStore::padrao);
    }
}
