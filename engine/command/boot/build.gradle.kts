plugins {
    id("sectile.engine")
}

dependencies {
    implementation(project(":engine:api"))
    implementation(project(":engine:command:internal"))
}
