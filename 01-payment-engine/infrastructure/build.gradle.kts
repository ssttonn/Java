dependencies {
    implementation(project(":application"))

    // Spring Data R2DBC (Reactive) + PostgreSQL Driver
    implementation("org.springframework.boot:spring-boot-starter-data-r2dbc")
    runtimeOnly("org.postgresql:r2dbc-postgresql")

    // Database Migration
    implementation("org.flywaydb:flyway-core")

    // Kafka & Redis
    implementation("org.springframework.kafka:spring-kafka")
    implementation("org.springframework.boot:spring-boot-starter-data-redis")
}