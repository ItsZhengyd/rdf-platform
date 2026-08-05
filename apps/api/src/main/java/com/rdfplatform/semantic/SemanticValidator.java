package com.rdfplatform.semantic;

import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.shacl.ShaclValidator;
import org.apache.jena.shacl.Shapes;
import org.apache.jena.shacl.ValidationReport;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

@Component
public class SemanticValidator {
    private final Shapes shapes;

    public SemanticValidator() {
        Model shapeModel = ModelFactory.createDefaultModel();
        try (InputStream input = SemanticValidator.class.getResourceAsStream("/shapes/fde-shapes.ttl")) {
            if (input == null) {
                throw new IllegalStateException("Missing SHACL resource: shapes/fde-shapes.ttl");
            }
            RDFDataMgr.read(shapeModel, input, Lang.TURTLE);
            this.shapes = Shapes.parse(shapeModel.getGraph());
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot load SHACL shapes", exception);
        }
    }

    public void validate(Model model) {
        ValidationReport report = ShaclValidator.get().validate(shapes, model.getGraph());
        if (!report.conforms()) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            RDFDataMgr.write(output, report.getModel(), Lang.TURTLE);
            String details = output.toString(StandardCharsets.UTF_8);
            throw new SemanticValidationException(details.length() > 4000
                    ? details.substring(0, 4000)
                    : details);
        }
    }

    public static class SemanticValidationException extends RuntimeException {
        public SemanticValidationException(String message) {
            super(message);
        }
    }
}
