FROM eclipse-temurin:25-jre
WORKDIR /app
COPY build/image/ /app/
RUN mkdir -p /app/outputs
# The two -XX options avoid a bug in Java's C2 compiler (JDK-8385993): see c2MergeBugArgs in
# build.gradle.kts, and drop them together
ENTRYPOINT [ \
  "java", \
  "-Xms1g", \
  "-Xmx8g", \
  "-XX:+UnlockDiagnosticVMOptions", \
  "-XX:-ReduceAllocationMerges", \
  "--enable-native-access=ALL-UNNAMED", \
  "-Djava.util.logging.config.file=/app/logging.properties", \
  "-cp", "/app/SURIMI-POSEIDON.jar:/app/lib/*", \
  "eu.project.surimi.poseidon.server.Server" \
]
# The port on which to listen for gRPC requests can be changed but defaults to 50051
CMD ["-p", "50051"]
