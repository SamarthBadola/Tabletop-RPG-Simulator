package com.github.sbadolankaur.rpg.platform.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.thymeleaf.spring6.templateresolver.SpringResourceTemplateResolver;
import org.thymeleaf.templatemode.TemplateMode;

@Configuration(proxyBeanMethods = false)
class DemoTemplates implements WebMvcConfigurer {
  private final boolean livePlayerView;

  DemoTemplates(@Value("${features.player-live-view:false}") boolean livePlayerView) {
    this.livePlayerView = livePlayerView;
  }

  @Override
  public void addResourceHandlers(ResourceHandlerRegistry registry) {
    registry
        .addResourceHandler("/js/media-demo/**")
        .addResourceLocations("classpath:/static-demo/media/");
    if (livePlayerView)
      registry
          .addResourceHandler("/js/live-demo/**")
          .addResourceLocations("classpath:/static-demo/");
  }

  @Bean
  SpringResourceTemplateResolver demoTemplateResolver(ApplicationContext context) {
    var resolver = new SpringResourceTemplateResolver();
    resolver.setApplicationContext(context);
    resolver.setPrefix("classpath:/templates-demo/");
    resolver.setSuffix(".html");
    resolver.setTemplateMode(TemplateMode.HTML);
    resolver.setCharacterEncoding("UTF-8");
    resolver.setOrder(2);
    resolver.setCheckExistence(true);
    return resolver;
  }
}
