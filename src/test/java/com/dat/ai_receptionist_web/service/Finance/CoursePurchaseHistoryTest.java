package com.dat.ai_receptionist_web.service.Finance;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.repository.Finance.CoursePurchaseRepository;
import com.dat.ai_receptionist_web.mapper.Finance.CoursePurchaseMapper;
import com.dat.ai_receptionist_web.dto.Catalog.CourseDTO;
import com.dat.ai_receptionist_web.dto.Finance.CoursePurchaseDTO;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
class CoursePurchaseHistoryTest {
 @Test void groupsCoursesAndDeduplicatesPurchases() {
  var repo=mock(CoursePurchaseRepository.class);
  var mapper=mock(CoursePurchaseMapper.class);
  var access=mock(WalletAccessPolicy.class);
  var context=mock(CurrentAccessContextResolver.class);
  var svc=new CoursePurchaseService(access,context,repo,mapper,null,null,null);
  UUID person=UUID.randomUUID(),tenant=UUID.randomUUID(),course=UUID.randomUUID(),purchase=UUID.randomUUID();
  var row=mock(CoursePurchaseRepository.HistoryRow.class);
  when(row.getCourseId()).thenReturn(course);when(row.getCoursePurchaseId()).thenReturn(purchase);
  when(repo.findHistoryByPersonId(person,tenant)).thenReturn(List.of(row,row));
  when(mapper.toCourseBrief(row)).thenReturn(new CourseDTO.BriefResponse(course,"Course",null,0,0,null,null,null,null));
  when(mapper.toBriefResponse(row)).thenReturn(new CoursePurchaseDTO.BriefResponse(purchase,null,null,"Plan",null,null,null,null,null));
  try(MockedStatic<TenantContext> tc=mockStatic(TenantContext.class)) {
   tc.when(TenantContext::requireTenantId).thenReturn(tenant);
   var result=svc.historyByPerson(person);
   assertThat(result).hasSize(1);assertThat(result.getFirst().purchases()).hasSize(1);
   verify(access).requireCanReadPersonWallet(null,person);
   verify(mapper,times(1)).toBriefResponse(row);
   when(repo.findHistoryByPersonId(person,tenant)).thenReturn(List.of());
   assertThat(svc.historyByPerson(person)).isEmpty();
  }
 }
 @Test void deniesAccessBeforeQuery() {
  var repo=mock(CoursePurchaseRepository.class);var access=mock(WalletAccessPolicy.class);
  var svc=new CoursePurchaseService(access,mock(CurrentAccessContextResolver.class),repo,null,null,null,null);
  UUID person=UUID.randomUUID();doThrow(new IllegalStateException("denied")).when(access).requireCanReadPersonWallet(null,person);
  assertThatThrownBy(()->svc.historyByPerson(person)).isInstanceOf(IllegalStateException.class);
  verifyNoInteractions(repo);
 }
}
