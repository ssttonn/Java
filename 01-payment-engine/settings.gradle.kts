plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "0.8.0"
}

rootProject.name = "payment-engine"

include("domain")
include("application")
include("infrastructure")
include("presentation")
include("bootstrap")