package com.dat.ai_receptionist_web.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.nio.file.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
class MarketingAuthorizationContractTest {
    @Test void everyAdministrativeEndpointHasPermission()
    throws Exception {
        String base="com.dat.ai_receptionist_web.controller.Marketing.";
        for(String c:List.of("MarketingTeam","MarketingTeamMember","MarketingContent","MarketingContentContributor","MarketingSocialAccount",
        "MarketingContentMetricSnapshot","MarketingReferralEvent","MarketingTarget")) {
            var type=Class.forName(base+c+"Controller");
            for(var m:type.getDeclaredMethods()) {
                if(!java.lang.reflect.Modifier.isPublic(m.getModifiers()))continue;
                if(m.getName().equals("visit")||m.getName().equals("chat")||m.getName().equals("bootstrap"))continue;
                assertThat(m.getAnnotation(PreAuthorize.class)).as(type.getSimpleName()+"."+m.getName()).isNotNull();
            }
        }
    }
    @Test void socialResponseCannotExposeCredential()
    throws Exception {
        var record=Class.forName("com.dat.ai_receptionist_web.dto.Marketing.MarketingSocialAccountDTO$Response");
        assertThat(Arrays.stream(record.getRecordComponents()).map(java.lang.reflect.RecordComponent::getName)).doesNotContain("credentialRef",
        "accessToken","accessTokenEncrypted","refreshToken");
    }
    @Test void snapshotHasNoClientWriteEndpoints()
    throws Exception {
        var c=Class.forName("com.dat.ai_receptionist_web.controller.Marketing.MarketingContentMetricSnapshotController");
        for(var m:c.getDeclaredMethods()) {
            assertThat(m.getAnnotation(PostMapping.class)).isNull();
            assertThat(m.getAnnotation(PutMapping.class)).isNull();
            assertThat(m.getAnnotation(DeleteMapping.class)).isNull();
        }
    }
    @Test void routesAreUniqueAcrossAllEightControllers()
    throws Exception {
        var routes=new HashSet<String>();
        for(String name:List.of("MarketingTeam","MarketingTeamMember","MarketingContent","MarketingContentContributor","MarketingSocialAccount",
        "MarketingContentMetricSnapshot","MarketingReferralEvent","MarketingTarget")) {
            Class<?> type=Class.forName("com.dat.ai_receptionist_web.controller.Marketing."+name+"Controller");
            var base=org.springframework.core.annotation.AnnotatedElementUtils.findMergedAnnotation(type,RequestMapping.class);
            String prefix=base==null?"":base.value()[0];
            for(var method:type.getDeclaredMethods()) {
                var mapping=org.springframework.core.annotation.AnnotatedElementUtils.findMergedAnnotation(method,RequestMapping.class);
                if(mapping==null)continue;
                for(String path:mapping.value())for(var verb:mapping.method()) {
                    String key=verb+" "+(prefix+path).replaceAll("[{][^}]+[}]","{}")
                            + Arrays.toString(Arrays.stream(mapping.params()).sorted().toArray());
                    assertThat(routes.add(key)).as(key).isTrue();
                }
            }
        }
        assertThat(routes.size()).isGreaterThan(60);
    }
}
