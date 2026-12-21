package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.controller.Game.GameRunController;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class GameRunControllerMappingTest {
    @Test
    void exposesOnlyTheClimbingRunApi() {
        var mvc = MockMvcBuilders.standaloneSetup(new GameRunController(mock(GameRunService.class))).build();
        var endpoints = mvc.getDispatcherServlet().getWebApplicationContext()
                .getBean(RequestMappingHandlerMapping.class).getHandlerMethods();

        assertThat(endpoints.entrySet()).anySatisfy(endpoint -> {
            assertThat(endpoint.getKey().getPatternValues()).containsExactly("/api/v1/game/tutorial-flags");
            assertThat(endpoint.getKey().getMethodsCondition().getMethods()).containsExactly(RequestMethod.PATCH);
            assertThat(endpoint.getValue().getMethod().getName()).isEqualTo("updateTutorialFlags");
        }).anySatisfy(endpoint -> {
            assertThat(endpoint.getKey().getPatternValues()).containsExactly("/api/v1/game/runs/{runId}/complete");
            assertThat(endpoint.getKey().getMethodsCondition().getMethods()).containsExactly(RequestMethod.POST);
            assertThat(endpoint.getValue().getMethod().getName()).isEqualTo("completeRun");
        });

        var allPatterns = endpoints.keySet().stream()
                .flatMap(k -> k.getPatternValues().stream()).toList();
        assertThat(allPatterns).noneMatch(p -> p.contains("boss") || p.contains("offers")
                || p.contains("loadout/ultimate") || p.endsWith("/loadout") || p.contains("techniques"));
    }
}
