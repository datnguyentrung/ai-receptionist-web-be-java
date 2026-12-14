package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.domain.Marketing.*;
import com.dat.ai_receptionist_web.dto.Marketing.*;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.mapper.Marketing.*;
import com.dat.ai_receptionist_web.repository.Marketing.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import java.time.*;
import java.util.*;
@Service
@RequiredArgsConstructor
@Transactional(readOnly=true)
public class MarketingContentMetricSnapshotService {
    private final MarketingContentMetricSnapshotRepository repository;
    private final MarketingContentMetricSnapshotMapper mapper;
    private final MarketingContentMapper contentMapper;
    private final MarketingAccessService access;
    private final MarketingSocialAccountService socialAccountService;
    public MarketingContentDTO.Response latest(UUID id) {
        return contentMapper.toResponse(access.content(id));
    }
    public PageResponse<MarketingContentMetricSnapshotDTO.Response> history(UUID id,LocalDateTime from,LocalDateTime to,
    String granularity,Pageable page) {
        access.content(id);
        var end=to==null?LocalDateTime.now().plusSeconds(1):to;
        var start=from==null?end.minusDays(90):from;
        if(!end.isAfter(start)||java.time.temporal.ChronoUnit.DAYS.between(start,end)>366)throw MarketingAccessService.invalid("Metric history must be within 366 days");
        if(granularity!=null&&!granularity.equals("RAW")) {
            String unit=switch(granularity) {
                case "DAILY"->"day";
                case "WEEKLY"->"week";
                case "MONTHLY"->"month";
                default->throw MarketingAccessService.invalid("Invalid metric granularity");
            };
            var bounded=access.page(page,Set.of("capturedAt"));
            return PageResponse.of(repository.rollup(access.tenant(),id,start,end,unit,PageRequest.of(bounded.getPageNumber(),
            bounded.getPageSize())),mapper::toResponse);
        }
        Specification<MarketingContentMetricSnapshot> s=spec(id,start,end);
        return PageResponse.of(repository.findAll(s,access.page(page,Set.of("capturedAt"))),mapper::toResponse);
    }
    public record Growth(MarketingContentMetricSnapshotDTO.Response first,MarketingContentMetricSnapshotDTO.Response last,
    Long viewGrowth,Long likeGrowth,Long commentGrowth,Long shareGrowth,Long reachGrowth,Double viewGrowthPercentage,
    String status) {
    }
    public record ChannelTrendPoint(String date, Long views) {
    }
    public List<ChannelTrendPoint> channelViewsTrend(UUID socialAccountId, LocalDateTime from, LocalDateTime to) {
        socialAccountService.get(socialAccountId);
        var end = to == null ? LocalDateTime.now().plusSeconds(1) : to;
        var start = from == null ? end.minusDays(30) : from;
        if (!end.isAfter(start) || java.time.temporal.ChronoUnit.DAYS.between(start, end) > 366) {
            throw MarketingAccessService.invalid("Metric history must be within 366 days");
        }
        return repository.channelViewsTrend(access.tenant(), socialAccountId, start, end).stream()
                .map(row -> new ChannelTrendPoint(String.valueOf(row[0]), ((Number) row[1]).longValue()))
                .toList();
    }
    public Growth growth(UUID id,LocalDateTime from,LocalDateTime to) {
        access.content(id);
        var s=spec(id,from,to);
        var first=repository.findAll(s,PageRequest.of(0,1,Sort.by("capturedAt"))).stream().findFirst().orElse(null);
        var last=repository.findAll(s,PageRequest.of(0,1,Sort.by("capturedAt").descending())).stream().findFirst().orElse(null);
        if(first==null||last==null||first.getCapturedAt().equals(last.getCapturedAt()))return new Growth(first==null?null:mapper.toResponse(first),
        last==null?null:mapper.toResponse(last),null,null,null,null,null,null,"INSUFFICIENT_DATA");
        Long views=delta(first.getViewCount(),last.getViewCount());
        return new Growth(mapper.toResponse(first),mapper.toResponse(last),views,delta(first.getLikeCount(),last.getLikeCount()),
        delta(first.getCommentCount(),last.getCommentCount()),delta(first.getShareCount(),last.getShareCount()),delta(first.getReachCount(),
        last.getReachCount()),views==null||first.getViewCount()==0?null:100.0*views/first.getViewCount(),"AVAILABLE");
    }
    private Long delta(Long a,Long b) {
        return a==null||b==null?null:b-a;
    }
    private Specification<MarketingContentMetricSnapshot> spec(UUID id,LocalDateTime from,LocalDateTime to) {
        if(from!=null&&to!=null&&!to.isAfter(from))throw MarketingAccessService.invalid("Invalid time range");
        Specification<MarketingContentMetricSnapshot> s=access.<MarketingContentMetricSnapshot>scoped().and((r,q,b)->b.equal(r.get("marketingContent").get("marketingContentId"),
        id));
        if(from!=null)s=s.and((r,q,b)->b.greaterThanOrEqualTo(r.get("capturedAt"),from));
        if(to!=null)s=s.and((r,q,b)->b.lessThan(r.get("capturedAt"),to));
        return s;
    }
}
