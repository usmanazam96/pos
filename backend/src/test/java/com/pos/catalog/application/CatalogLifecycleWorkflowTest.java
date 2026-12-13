package com.pos.catalog.application;

import com.pos.PosApplication;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(classes = PosApplication.class, properties = {
    "spring.datasource.url=jdbc:h2:mem:catalog_lifecycle;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa", "spring.datasource.password=", "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.flyway.locations=classpath:db/migration"})
class CatalogLifecycleWorkflowTest extends CatalogLifecycleWorkflowContract {}
