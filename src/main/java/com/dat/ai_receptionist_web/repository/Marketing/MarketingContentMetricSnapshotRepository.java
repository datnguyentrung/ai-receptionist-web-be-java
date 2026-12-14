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

    @Query(value="""
  SELECT to_char(daily.bucket_day, 'YYYY-MM-DD') AS day_label, COALESCE(SUM(daily.view_count), 0) AS total_views
  FROM (
    SELECT DISTINCT ON (s.marketing_content_id, date_trunc('day', s.captured_at))
      date_trunc('day', s.captured_at) AS bucket_day,
      s.view_count
    FROM marketing.marketing_content_metric_snapshot s
    JOIN marketing.marketing_content c
      ON c.marketing_content_id = s.marketing_content_id
     AND c.tenant_id = s.tenant_id
    WHERE s.tenant_id = :tenant
      AND c.marketing_social_account_id = :socialAccountId
      AND s.captured_at >= :fromDate
      AND s.captured_at < :toDate
      AND s.view_count IS NOT NULL
    ORDER BY s.marketing_content_id, date_trunc('day', s.captured_at), s.captured_at DESC
  ) daily
  GROUP BY daily.bucket_day
  ORDER BY daily.bucket_day ASC
  """,
    nativeQuery=true)
    List<Object[]> channelViewsTrend(UUID tenant, UUID socialAccountId,
    java.time.LocalDateTime fromDate, java.time.LocalDateTime toDate);
}
