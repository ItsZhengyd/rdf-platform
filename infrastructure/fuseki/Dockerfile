FROM eclipse-temurin:21-jre

ARG JENA_VERSION=6.1.0
ARG JENA_FUSEKI_SHA1=b59760331e53f662a7a5ce0481bdf3e58611ee94

ADD https://repo1.maven.org/maven2/org/apache/jena/jena-fuseki-server/${JENA_VERSION}/jena-fuseki-server-${JENA_VERSION}.jar /opt/fuseki/fuseki-server.jar
RUN echo "${JENA_FUSEKI_SHA1}  /opt/fuseki/fuseki-server.jar" | sha1sum -c - \
    && chmod 0444 /opt/fuseki/fuseki-server.jar \
    && useradd --system --uid 10001 fuseki \
    && mkdir -p /fuseki/databases/rdf \
    && chown -R fuseki /fuseki

USER fuseki
WORKDIR /fuseki
EXPOSE 3030
ENTRYPOINT ["java", "-jar", "/opt/fuseki/fuseki-server.jar"]
CMD ["--update", "--loc=/fuseki/databases/rdf", "/rdf"]
