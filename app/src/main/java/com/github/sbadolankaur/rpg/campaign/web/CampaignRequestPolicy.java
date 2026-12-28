package com.github.sbadolankaur.rpg.campaign.web;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration(proxyBeanMethods = false)
class CampaignRequestPolicy implements WebMvcConfigurer {
  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry
        .addInterceptor(
            new HandlerInterceptor() {
              @Override
              public boolean preHandle(
                  HttpServletRequest request, HttpServletResponse response, Object handler) {
                response.addHeader("Vary", "HX-Request");
                response.setHeader("Cache-Control", "no-store");
                if ("POST".equals(request.getMethod())) {
                  checkOrigin(request);
                  checkType(request);
                }
                return true;
              }
            })
        .addPathPatterns("/campaigns", "/campaigns/**", "/join", "/register", "/imports");
  }

  static void checkOrigin(HttpServletRequest request) {
    String origin = request.getHeader("Origin");
    if (origin == null) {
      return;
    }
    try {
      URI uri = URI.create(origin);
      int port = uri.getPort() >= 0 ? uri.getPort() : "https".equals(uri.getScheme()) ? 443 : 80;
      if (request.getScheme().equalsIgnoreCase(uri.getScheme())
          && request.getServerName().equalsIgnoreCase(uri.getHost())
          && request.getServerPort() == port
          && uri.getUserInfo() == null
          && uri.getRawPath().isEmpty()
          && uri.getRawQuery() == null
          && uri.getRawFragment() == null) {
        return;
      }
    } catch (IllegalArgumentException ignored) {
      // Do not copy a malformed Origin into the response.
    }
    throw new CampaignException(CampaignException.Code.CSRF_INVALID);
  }

  /** The documented upload routes take multipart forms. Other commands take urlencoded forms. */
  private static final java.util.regex.Pattern UPLOAD =
      java.util.regex.Pattern.compile(
          "/campaigns/[0-9a-f-]{36}/(?:monsters/[^/]+/images|characters(?:/[0-9a-f-]{36}/portraits)?"
              + "|scenes/[0-9a-f-]{36}/images|sounds|handouts|packs)|/imports");

  private static void checkType(HttpServletRequest request) {
    String contentType = request.getContentType();
    if (contentType == null) {
      return;
    }
    try {
      var type = MediaType.parseMediaType(contentType);
      if (MediaType.APPLICATION_FORM_URLENCODED.includes(type)) {
        return;
      }
      if (MediaType.MULTIPART_FORM_DATA.includes(type)
          && UPLOAD.matcher(ArchiveMultipartFilter.path(request)).matches()) {
        return;
      }
    } catch (IllegalArgumentException ignored) {
      // Treat malformed and unsupported values alike.
    }
    throw new CampaignException(CampaignException.Code.VALIDATION_FAILED);
  }
}
