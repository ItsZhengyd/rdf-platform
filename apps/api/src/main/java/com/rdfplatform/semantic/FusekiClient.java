package com.rdfplatform.semantic;

import com.rdfplatform.shared.PlatformProperties;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;

@Component
public class FusekiClient {
    private static final MediaType TURTLE = MediaType.parseMediaType("text/turtle");

    private final RestClient client;
    private final PlatformProperties properties;

    public FusekiClient(RestClient.Builder builder, PlatformProperties properties) {
        this.properties = properties;
        this.client = builder.baseUrl(properties.semantic().fusekiBaseUrl()).build();
    }

    public void replaceGraph(String graphUri, Model model) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        RDFDataMgr.write(output, model, Lang.TURTLE);
        client.put()
                .uri(uriBuilder -> uriBuilder
                        .pathSegment(properties.semantic().dataset(), "data")
                        .queryParam("graph", graphUri)
                        .build())
                .contentType(TURTLE)
                .body(output.toByteArray())
                .retrieve()
                .toBodilessEntity();
    }

    public Model readGraph(String graphUri) {
        byte[] body = client.get()
                .uri(uriBuilder -> uriBuilder
                        .pathSegment(properties.semantic().dataset(), "data")
                        .queryParam("graph", graphUri)
                        .build())
                .accept(TURTLE)
                .retrieve()
                .body(byte[].class);
        Model model = ModelFactory.createDefaultModel();
        if (body != null && body.length > 0) {
            RDFDataMgr.read(model, new ByteArrayInputStream(body), Lang.TURTLE);
        }
        return model;
    }

    public boolean available() {
        try {
            client.get()
                    .uri(URI.create(properties.semantic().fusekiBaseUrl() + "/$/ping"))
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (RuntimeException exception) {
            return false;
        }
    }
}
