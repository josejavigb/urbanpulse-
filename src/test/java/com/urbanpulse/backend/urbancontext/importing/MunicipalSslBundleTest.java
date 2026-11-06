package com.urbanpulse.backend.urbancontext.importing;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.ssl.SslAutoConfiguration;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.util.HexFormat;
import static org.assertj.core.api.Assertions.*;

@Tag("regression")
class MunicipalSslBundleTest {
    @Test
    void configuredBundle_loadsPackagedPublicFnmtRootsAndCreatesImporterClient() {
        new ApplicationContextRunner().withInitializer(new ConfigDataApplicationContextInitializer())
                .withConfiguration(AutoConfigurations.of(SslAutoConfiguration.class))
                .withUserConfiguration(ClientConfiguration.class).run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(MunicipalSourceClient.class);
                    var stores = context.getBean(SslBundles.class).getBundle("municipal").getStores();
                    assertThat(stores.getKeyStore()).isNull();
                    var trust = stores.getTrustStore();
                    assertThat(trust.size()).isEqualTo(2);
                    var fingerprints = new java.util.HashSet<String>();
                    for (var aliases = trust.aliases(); aliases.hasMoreElements();) {
                        var certificate = (X509Certificate) trust.getCertificate(aliases.nextElement());
                        assertThat(certificate.getBasicConstraints()).isGreaterThanOrEqualTo(0);
                        certificate.checkValidity(); certificate.verify(certificate.getPublicKey());
                        fingerprints.add(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded())));
                    }
                    assertThat(fingerprints).containsExactlyInAnyOrder(
                            "ebc5570c29018c4d67b1aa127baf12f703b4611ebc17b7dab5573894179b93fa",
                            "554153b13d2cf9ddb753bfbe1a4e0ae08d0aa4187058fe60a2b862b2e4b87bcb");
                });
    }
    @Configuration(proxyBeanMethods = false)
    @Import(MunicipalSourceClient.class)
    static class ClientConfiguration {}
}
