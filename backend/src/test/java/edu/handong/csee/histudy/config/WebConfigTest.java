package edu.handong.csee.histudy.config;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import edu.handong.csee.histudy.service.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;

class WebConfigTest {

  @Test
  void 정적리소스는_배너경로만_등록한다() {
    // given
    WebConfig webConfig = new WebConfig(mock(JwtService.class));
    ReflectionTestUtils.setField(webConfig, "imageBasePath", "/images/");
    ReflectionTestUtils.setField(webConfig, "imageBaseLocation", "/webapp/image/");
    ResourceHandlerRegistry registry = mock(ResourceHandlerRegistry.class);
    ResourceHandlerRegistration registration = mock(ResourceHandlerRegistration.class);
    when(registry.addResourceHandler("/images/banner/**")).thenReturn(registration);

    // when
    webConfig.addResourceHandlers(registry);

    // then
    verify(registry).addResourceHandler("/images/banner/**");
    verify(registration).addResourceLocations("file:///webapp/image/banner/");
    verifyNoMoreInteractions(registry);
  }

  @Test
  void 슬래시가_없는_설정값도_배너정적경로로_정규화한다() {
    // given
    WebConfig webConfig = new WebConfig(mock(JwtService.class));
    ReflectionTestUtils.setField(webConfig, "imageBasePath", "images");
    ReflectionTestUtils.setField(webConfig, "imageBaseLocation", "/webapp/image");
    ResourceHandlerRegistry registry = mock(ResourceHandlerRegistry.class);
    ResourceHandlerRegistration registration = mock(ResourceHandlerRegistration.class);
    when(registry.addResourceHandler("/images/banner/**")).thenReturn(registration);

    // when
    webConfig.addResourceHandlers(registry);

    // then
    verify(registry).addResourceHandler("/images/banner/**");
    verify(registration).addResourceLocations("file:///webapp/image/banner/");
    verifyNoMoreInteractions(registry);
  }
}
