package com.jeffgicharu.karo.simulators.bank;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.ws.wsdl.wsdl11.DefaultWsdl11Definition;
import org.springframework.xml.xsd.SimpleXsdSchema;
import org.springframework.xml.xsd.XsdSchema;

@Configuration(proxyBeanMethods = false)
class WebServiceConfiguration {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    XsdSchema statementsSchema() {
        return new SimpleXsdSchema(new ClassPathResource("xsd/harambee-statements-v1.xsd"));
    }

    /** Published at /ws/statements.wsdl, generated from the schema. */
    @Bean(name = "statements")
    DefaultWsdl11Definition statementsWsdl(XsdSchema statementsSchema) {
        var wsdl = new DefaultWsdl11Definition();
        wsdl.setPortTypeName("StatementPort");
        wsdl.setLocationUri("/ws");
        wsdl.setTargetNamespace(StatementEndpoint.NAMESPACE);
        wsdl.setSchema(statementsSchema);
        return wsdl;
    }
}
