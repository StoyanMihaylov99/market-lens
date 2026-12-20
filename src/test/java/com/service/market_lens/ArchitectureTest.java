package com.service.market_lens;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/**
 * Package boundaries from CONTEXT.md, verified on the compiled main classes (tests excluded, so test helpers may
 * cross boundaries).
 */
@AnalyzeClasses(packages = "com.service.market_lens", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    private static final String ROOT = "com.service.market_lens";

    /** "The LLM never does the math": metrics is pure Java over domain records — no Spring, I/O, web or vendors. */
    @ArchTest
    static final ArchRule metricsIsPure = classes().that().resideInAPackage(ROOT + ".metrics..")
            .should().onlyDependOnClassesThat().resideInAnyPackage(
                    ROOT + ".metrics..",
                    ROOT + ".marketdata",   // domain records only, not adapter sub-packages
                    "java.lang..", "java.math..", "java.time..", "java.util..",
                    "org.jspecify.annotations..")
            .because("metrics must be deterministic functions over domain records");

    /** Scoring logic uses Spring only for wiring and configuration binding. */
    @ArchTest
    static final ArchRule scoringHasNoIoOrWeb = noClasses().that().resideInAPackage(ROOT + ".analysis.scoring..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    ROOT + ".marketdata..", ROOT + ".api..",
                    "org.springframework.web..", "org.springframework.http..", "java.net..", "java.io..",
                    "jakarta.persistence..", "org.springframework.data..")
            .because("scoring works on computed metrics only");

    /** Vendor types stay inside their adapter package. */
    @ArchTest
    static final ArchRule vendorTypesStayInAdapter = noClasses()
            .that().resideOutsideOfPackage(ROOT + ".marketdata.alphavantage..")
            .should().dependOnClassesThat().resideInAPackage(ROOT + ".marketdata.alphavantage..")
            .because("business logic depends on the MarketDataProvider port, never on a vendor");

    /** The domain port and records know nothing about features that use them. */
    @ArchTest
    static final ArchRule marketDataDomainIsIndependent = noClasses().that().resideInAPackage(ROOT + ".marketdata")
            .should().dependOnClassesThat().resideInAnyPackage(
                    ROOT + ".api..", ROOT + ".analysis..", ROOT + ".metrics..", ROOT + ".config..", ROOT + ".watchlist..");

    /**
     * The LLM feature is generic (prompt in, validated record out) and knows no other feature, so it can become its own
     * module later (decision D6). Features use it only through its public interface.
     */
    @ArchTest
    static final ArchRule aiKnowsNoOtherFeature = noClasses().that().resideInAPackage(ROOT + ".ai..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    ROOT + ".analysis..", ROOT + ".metrics..", ROOT + ".marketdata..", ROOT + ".api..",
                    ROOT + ".watchlist..")
            .because("ai must stay movable to its own module");

    /**
     * Spring AI types stay in the two integration features: ai (the LLM, like market data vendor types stay in their
     * adapter) and mcp (the MCP server and its tool annotations).
     */
    @ArchTest
    static final ArchRule springAiStaysInAiAndMcp = noClasses()
            .that().resideOutsideOfPackages(ROOT + ".ai..", ROOT + ".mcp..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "org.springframework.ai..", "com.anthropic..", "io.modelcontextprotocol..")
            .because("features call the LLM through ai.StructuredOutputClient only");

    /**
     * OpenAPI documentation is a concern of the REST edge: the records it describes stay free of documentation
     * dependencies (api.RecordSchemaConverter reads their nullability instead).
     */
    @ArchTest
    static final ArchRule openApiStaysInApi = noClasses().that().resideOutsideOfPackage(ROOT + ".api..")
            .should().dependOnClassesThat().resideInAnyPackage("io.swagger..", "org.springdoc..")
            .because("only the REST API is documented with OpenAPI");

    /** The MCP server is an edge like the REST API: nothing depends on it, so it can move to its own module (D6). */
    @ArchTest
    static final ArchRule nothingDependsOnMcp = noClasses().that().resideOutsideOfPackage(ROOT + ".mcp..")
            .should().dependOnClassesThat().resideInAPackage(ROOT + ".mcp..");

    /** Nothing depends on the web layer. */
    @ArchTest
    static final ArchRule nothingDependsOnApi = noClasses().that().resideOutsideOfPackage(ROOT + ".api..")
            .should().dependOnClassesThat().resideInAPackage(ROOT + ".api..");

    /** Cross-cutting config and cache are used by features, never the reverse. */
    @ArchTest
    static final ArchRule crossCuttingDependsOnNoFeature = noClasses()
            .that().resideInAnyPackage(ROOT + ".config..", ROOT + ".cache..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    ROOT + ".api..", ROOT + ".analysis..", ROOT + ".metrics..", ROOT + ".marketdata..", ROOT + ".ai..",
                    ROOT + ".watchlist..")
            .because("features declare their caches (CacheSpec beans); the cache package knows none of them");

    /** Features get the cached provider; only the market-data package itself touches the raw vendor adapter. */
    @ArchTest
    static final ArchRule onlyMarketDataUsesTheVendorAdapterDirectly = noClasses()
            .that().resideOutsideOfPackage(ROOT + ".marketdata..")
            .should().dependOnClassesThat().haveFullyQualifiedName(ROOT + ".marketdata.VendorAdapter")
            .because("injecting the vendor adapter would bypass the cache");

    /**
     * The database is used by the features that own tables (analysis: the history; watchlist), through their own
     * entities and repositories. Nothing else, the REST edge included, touches JPA.
     */
    @ArchTest
    static final ArchRule persistenceStaysInItsFeatures = noClasses()
            .that().resideOutsideOfPackages(ROOT + ".analysis", ROOT + ".watchlist..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "jakarta.persistence..", "org.hibernate..", "org.springframework.data.jpa..")
            .because("other features and the API see records, not entities");

    /** Entities and repositories are feature internals: other packages get detached records from a service. */
    @ArchTest
    static final ArchRule entitiesAndRepositoriesArePackagePrivate = classes()
            .that().areAnnotatedWith("jakarta.persistence.Entity")
            .or().areAssignableTo("org.springframework.data.repository.Repository")
            .should().notBePublic()
            .because("a lazily loaded entity outside its service's transaction fails (open-in-view is off)");

    /** The scheduler and the REST API use watchlists; the analysis feature knows nothing about them. */
    @ArchTest
    static final ArchRule onlyTheApiUsesWatchlists = noClasses()
            .that().resideOutsideOfPackages(ROOT + ".watchlist..", ROOT + ".api..")
            .should().dependOnClassesThat().resideInAPackage(ROOT + ".watchlist..");

    @ArchTest
    static final ArchRule noCyclesBetweenFeatures = slices().matching(ROOT + ".(*)..").should().beFreeOfCycles();
}
