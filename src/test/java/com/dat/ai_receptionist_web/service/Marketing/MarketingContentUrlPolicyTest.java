package com.dat.ai_receptionist_web.service.Marketing;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
class MarketingContentUrlPolicyTest {
    @Test void youtubeFormsHaveOneIdentity()
    {
        var a=MarketingContentUrlPolicy.parse("https://youtu.be/dQw4w9WgXcQ?si=tracking");
        var b=MarketingContentUrlPolicy.parse("https://www.youtube.com/watch?v=dQw4w9WgXcQ&utm_source=test");
        var c=MarketingContentUrlPolicy.parse("https://www.youtube.com/shorts/dQw4w9WgXcQ");
        assertThat(a).isEqualTo(b).isEqualTo(c);
    }
    @Test void tiktokTrackingIsRemoved()
    {
        assertThat(MarketingContentUrlPolicy.parse("https://www.tiktok.com/@club/video/123456?utm_source=abc").canonicalUrl()).isEqualTo("https://www.tiktok.com/@club/video/123456");
    }
    @Test void facebookMobileUrlNormalizes()
    {
        assertThat(MarketingContentUrlPolicy.parse("https://m.facebook.com/club/posts/123?tracking=abc").canonicalUrl()).isEqualTo("https://www.facebook.com/club/posts/123");
    }
    @Test void rejectsSsrfAndHostConfusion()
    {
        for(String url:new String[] {
            "http://youtube.com/watch?v=dQw4w9WgXcQ","https://127.0.0.1/watch?v=dQw4w9WgXcQ","https://www.youtube.com.evil.test/watch?v=dQw4w9WgXcQ",
            "https://evil@youtube.com/watch?v=dQw4w9WgXcQ","https://youtube.com:8443/watch?v=dQw4w9WgXcQ","file:///etc/passwd",
            "https://youtube.com/redirect?url=https://127.0.0.1","https://vm.tiktok.com/abc"
        })assertThatThrownBy(()->MarketingContentUrlPolicy.parse(url)).isInstanceOf(com.dat.ai_receptionist_web.error.ApiException.class);
    }
}
