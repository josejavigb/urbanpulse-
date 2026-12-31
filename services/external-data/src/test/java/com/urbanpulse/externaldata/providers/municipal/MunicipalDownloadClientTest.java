package com.urbanpulse.externaldata.providers.municipal;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import com.urbanpulse.externaldata.ExternalSource;
import java.io.IOException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class MunicipalDownloadClientTest {
    private MockRestServiceServer server;
    private MunicipalDownloadClient client;

    @BeforeEach
    void setUp() {
        var builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new MunicipalDownloadClient(builder.build());
    }

    @Test
    void download_fixedMunicipalSources_preservesBytesIncludingEmtArray() throws Exception {
        for (var source : new ExternalSource[]{ExternalSource.NEIGHBOURHOODS, ExternalSource.DISTRICTS, ExternalSource.BUS_STOPS}) {
            server.reset();
            String body = source == ExternalSource.BUS_STOPS ? "[{\"paradas\":[]}]" : "{\"type\":\"FeatureCollection\"}";
            server.expect(requestTo(MunicipalDownloadClient.sourceUri(source))).andExpect(headerDoesNotExist("api_key"))
                    .andRespond(withSuccess(body, MediaType.parseMediaType("application/geo+json")));
            assertThat(client.download(source)).isEqualTo(body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            server.verify();
        }
    }

    @Test
    void download_nonMunicipalSource_rejectsBeforeRequest() {
        assertThatThrownBy(() -> client.download(ExternalSource.AEMET)).isInstanceOf(IllegalArgumentException.class);
        server.verify();
    }

    @Test
    void download_redirectOrUnavailableResponse_failsWithoutPublishing() {
        for (var status : new HttpStatus[]{HttpStatus.FOUND, HttpStatus.FORBIDDEN, HttpStatus.SERVICE_UNAVAILABLE}) {
            server.reset();
            server.expect(requestTo(MunicipalDownloadClient.sourceUri(ExternalSource.DISTRICTS)))
                    .andRespond(withStatus(status).header("Location", "https://untrusted.example"));
            assertThatThrownBy(() -> client.download(ExternalSource.DISTRICTS)).isInstanceOf(IOException.class);
            server.verify();
        }
    }

    @Test
    void download_emptyOrOversizeResponse_failsClosed() {
        for (String body : new String[]{"", " ".repeat(16 * 1024 * 1024 + 1)}) {
            server.reset();
            server.expect(requestTo(MunicipalDownloadClient.sourceUri(ExternalSource.DISTRICTS)))
                    .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
            assertThatThrownBy(() -> client.download(ExternalSource.DISTRICTS)).isInstanceOf(IOException.class);
            server.verify();
        }
    }
}
