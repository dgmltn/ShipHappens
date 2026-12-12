rootProject.name = "ShipHappens"
enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

pluginManagement {
    includeBuild("build-logic")
    repositories {
        google { mavenContent { includeGroupAndSubgroups("androidx"); includeGroupAndSubgroups("com.android"); includeGroupAndSubgroups("com.google") } }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories {
        google { mavenContent { includeGroupAndSubgroups("androidx"); includeGroupAndSubgroups("com.android"); includeGroupAndSubgroups("com.google") } }
        mavenCentral()
    }
}

include(":domain")
include(":geo")
include(":data")
include(":design")
include(":source:api")
include(":source:webview")
include(":source:webview-testing")
include(":source:ups")
include(":source:usps")
include(":source:amazon")
include(":source:amzl")
include(":source:dhlecs")
include(":source:swiftx")
include(":source:fedex")
include(":ui")
include(":app-android")
