package com.urbanpulse.externaldata;

import static org.assertj.core.api.Assertions.*;

import com.urbanpulse.externaldata.providers.municipal.MunicipalDownloadClient;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class MunicipalDownloadConfigurationTest {
    @Autowired SslBundles bundles;

    @Test
    void secureClient_usesPublicMunicipalBundle_withoutMakingAnyRequest() throws Exception {
        var bundle = bundles.getBundle("municipal");
        assertThat(bundle.getStores().getTrustStore().size()).isPositive();
        assertThat(bundle.createSslContext()).isNotNull();
        assertThat(MunicipalDownloadClient.secure(bundles, Duration.ofSeconds(3), Duration.ofSeconds(5))).isNotNull();
    }
}
