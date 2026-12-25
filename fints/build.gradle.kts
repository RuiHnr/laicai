plugins {
    id("org.jetbrains.kotlin.jvm")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    api(project(":core"))
    // JAXB doesn't run on Android. It is only needed for transfers and for the library's own camt
    // parser, which GVKUmsAllCamtRaw replaces.
    implementation("com.github.hbci4j:hbci4j-core:4.1.19") {
        exclude(group = "jakarta.xml.bind")
        exclude(group = "org.glassfish.jaxb")
    }
    // hbci4j needs a validating XML parser, which Android doesn't ship. Its dependency xml-apis also
    // brings the org.w3c.dom interfaces that Android leaves out.
    implementation("xerces:xercesImpl:2.12.2")
    testImplementation("junit:junit:4.13.2")
}
