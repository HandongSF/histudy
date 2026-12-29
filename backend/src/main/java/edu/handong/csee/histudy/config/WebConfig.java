package edu.handong.csee.histudy.config;

import edu.handong.csee.histudy.interceptor.AuthenticationInterceptor;
import edu.handong.csee.histudy.service.JwtService;
import edu.handong.csee.histudy.util.ImageDirectories;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@RequiredArgsConstructor
public class WebConfig implements WebMvcConfigurer {

  private final JwtService jwtService;

  @Value("${custom.origin.allowed}")
  private String[] clients;

  @Value("${custom.path-patterns.exclude}")
  private String[] excludePathPatterns;

  @Value("${custom.path-patterns.include}")
  private String[] includePathPatterns;

  @Value("${custom.resource.path}")
  private String imageBasePath;

  @Value("${custom.resource.location}")
  private String imageBaseLocation;

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry
        .addInterceptor(new AuthenticationInterceptor(jwtService))
        .excludePathPatterns(excludePathPatterns)
        .addPathPatterns(includePathPatterns);
  }

  @Override
  public void addCorsMappings(CorsRegistry registry) {
    registry
        .addMapping("/**")
        .allowedOriginPatterns(clients)
        .allowedMethods("GET", "POST", "DELETE", "PATCH", "OPTIONS")
        .exposedHeaders("X-Request-ID")
        .allowCredentials(true);
  }

  @Override
  public void addResourceHandlers(ResourceHandlerRegistry registry) {
    String normalizedPath = ensureLeadingAndTrailingSlash(imageBasePath);
    String normalizedLocation = ensureTrailingSlash(imageBaseLocation);
    registry
        .addResourceHandler(normalizedPath + ImageDirectories.BANNER + "**")
        .addResourceLocations("file://" + normalizedLocation + ImageDirectories.BANNER);
  }

  private String ensureLeadingAndTrailingSlash(String path) {
    String withLeading = path.startsWith("/") ? path : "/" + path;
    return ensureTrailingSlash(withLeading);
  }

  private String ensureTrailingSlash(String path) {
    return path.endsWith("/") ? path : path + "/";
  }
}
