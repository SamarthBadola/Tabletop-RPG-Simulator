package com.github.sbadolankaur.rpg.platform.web;

import java.util.Set;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.thymeleaf.spring6.templateresolver.SpringResourceTemplateResolver;

@Configuration(proxyBeanMethods = false)
class DemoTemplatesConfiguration
    implements org.springframework.web.servlet.config.annotation.WebMvcConfigurer {
  @Override
  public void addResourceHandlers(
      org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry registry) {
    registry
        .addResourceHandler("/demo/immersion/**")
        .addResourceLocations("classpath:/static-demo/immersion/");
  }

  @Bean
  SpringResourceTemplateResolver demoTemplateResolver(ApplicationContext context) {
    var resolver = new SpringResourceTemplateResolver();
    resolver.setApplicationContext(context);
    resolver.setPrefix("classpath:/templates-demo/");
    resolver.setSuffix(".html");
    resolver.setCharacterEncoding("UTF-8");
    resolver.setCheckExistence(true);
    resolver.setOrder(2);
    resolver.setResolvablePatterns(Set.of("demo-*"));
    return resolver;
  }
}
