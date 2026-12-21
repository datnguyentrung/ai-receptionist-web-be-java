package com.dat.ai_receptionist_web.service.Core;

import com.dat.ai_receptionist_web.dto.Core.PersonListFilter;
import org.junit.jupiter.api.Test;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Pageable;

import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PersonServiceCacheContractTest {

    @Test
    void getAndGetByCodeUsePersonEpochAndFlagWithViewerScope() throws Exception {
        Method get = PersonService.class.getMethod("get", UUID.class);
        Cacheable getCache = get.getAnnotation(Cacheable.class);
        assertNotNull(getCache);
        assertEquals("redisCacheManager", getCache.cacheManager());
        assertTrue(getCache.key().contains("CacheDomain).PERSON"));
        assertTrue(getCache.key().contains("viewerScopeKey()"));
        assertTrue(getCache.condition().contains("@cacheFeatureFlags.isEnabled('person')"));

        Method getByCode = PersonService.class.getMethod("getByCode", String.class, boolean.class);
        Cacheable byCodeCache = getByCode.getAnnotation(Cacheable.class);
        assertNotNull(byCodeCache);
        assertEquals("redisCacheManager", byCodeCache.cacheManager());
        assertTrue(byCodeCache.key().contains("CacheDomain).PERSON"));
        assertTrue(byCodeCache.key().contains("viewerScopeKey()"));
        assertTrue(byCodeCache.condition().contains("@cacheFeatureFlags.isEnabled('person')"));
    }

    @Test
    void searchListIdentifyAndFaceMatchingAreNeverCached() throws Exception {
        assertNull(PersonService.class.getMethod("search", String.class, Pageable.class).getAnnotation(Cacheable.class));
        assertNull(PersonService.class.getMethod("list", Pageable.class).getAnnotation(Cacheable.class));
        assertNull(PersonService.class.getMethod("list", PersonListFilter.class, Pageable.class).getAnnotation(Cacheable.class));
        assertNull(PersonService.class.getMethod("findNearestPersonByEmbedding", List.class).getAnnotation(Cacheable.class));
        assertNull(PersonService.class.getMethod("findNearestPersonByEmbedding", List.class, float.class).getAnnotation(Cacheable.class));
        assertNull(PersonService.class.getMethod("identifyPerson", org.springframework.web.multipart.MultipartFile.class, String.class)
                .getAnnotation(Cacheable.class));
    }
}
