package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.dto.Marketing.MarketingContentDTO;
import com.dat.ai_receptionist_web.service.SocialPlatform.PlatformSupport;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class MarketingContentTitleTest {
    @Test void requestAccepts200AndRejects201Characters() {
        try(var factory=Validation.buildDefaultValidatorFactory()) {
            var validator=factory.getValidator();
            assertThat(validator.validateValue(MarketingContentDTO.CreateRequest.class,"title","a".repeat(200))).isEmpty();
            assertThat(validator.validateValue(MarketingContentDTO.CreateRequest.class,"title","a".repeat(201)))
                .singleElement().extracting(v->v.getMessage()).isEqualTo("Tiêu đề tối đa 200 ký tự");
        }
    }
    @Test void importedTitlesAreLimitedWithoutSplittingEmoji() {
        assertThat(PlatformSupport.title("a".repeat(255))).hasSize(200);
        assertThat(PlatformSupport.title("a".repeat(199)+"🥋")).isEqualTo("a".repeat(199));
        assertThat(PlatformSupport.title("a".repeat(198)+"🥋")).hasSize(200);
    }
}
