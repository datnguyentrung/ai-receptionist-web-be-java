package com.dat.ai_receptionist_web.repository.Marketing;

import com.dat.ai_receptionist_web.domain.Marketing.MarketingContentMetricSnapshot;
import org.springframework.data.jpa.repository.*;
import java.util.*;
public interface MarketingContentMetricSnapshotRepository extends JpaRepository<MarketingContentMetricSnapshot,UUID>,
JpaSpecificationExecutor<MarketingContentMetricSnapshot> {
    @Query(value="""
  SELECT bucketed.* FROM (
   SELECT DISTINCT ON(date_trunc(:granularity,s.captured_at)) s.*
   FROM marketing.marketing_content_metric_snapshot s
   WHERE s.tenant_id=:tenant AND s.marketing_content_id=:contentId AND s.captured_at>=:fromDate AND s.captured_at<:toDate
   ORDER BY date_trunc(:granularity,s.captured_at),s.captured_at DESC
  ) bucketed ORDER BY captured_at DESC
  """,
    countQuery="""
   SELECT count(DISTINCT date_trunc(:granularity,s.captured_at))
   FROM marketing.marketing_content_metric_snapshot s
   WHERE s.tenant_id=:tenant AND s.marketing_content_id=:contentId AND s.captured_at>=:fromDate AND s.captured_at<:toDate
  """,
    nativeQuery=true) org.springframework.data.domain.Page<MarketingContentMetricSnapshot> rollup(UUID tenant,UUID contentId,
    java.time.LocalDateTime fromDate,java.time.LocalDateTime toDate,String granularity,org.springframework.data.domain.Pageable page);
}
