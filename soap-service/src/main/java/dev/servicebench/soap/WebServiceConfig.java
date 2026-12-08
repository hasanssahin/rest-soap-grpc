package dev.servicebench.soap;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.ws.wsdl.wsdl11.DefaultWsdl11Definition;
import org.springframework.xml.xsd.SimpleXsdSchema;
import org.springframework.xml.xsd.XsdSchema;

/**
 * Contract-first configuration: the WSDL is derived at runtime from the XSD and published at
 * {@code /ws/catalog.wsdl}.
 *
 * <p>{@code @EnableWs} is intentionally absent: Spring Boot's web services auto-configuration
 * already enables Spring WS and registers the {@code MessageDispatcherServlet}, and it backs off
 * completely if the application declares {@code @EnableWs} itself.
 */
@Configuration
public class WebServiceConfig {

    public static final String NAMESPACE = "http://servicebench.dev/catalog";

    @Bean
    XsdSchema catalogSchema() {
        return new SimpleXsdSchema(new ClassPathResource("xsd/catalog.xsd"));
    }

    @Bean(name = "catalog")
    DefaultWsdl11Definition catalogWsdl(XsdSchema catalogSchema) {
        DefaultWsdl11Definition definition = new DefaultWsdl11Definition();
        definition.setPortTypeName("CatalogPort");
        definition.setLocationUri("/ws");
        definition.setTargetNamespace(NAMESPACE);
        definition.setSchema(catalogSchema);
        return definition;
    }
}
