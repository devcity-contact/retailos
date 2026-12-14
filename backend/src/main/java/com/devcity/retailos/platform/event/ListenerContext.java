package com.devcity.retailos.platform.event;

import com.devcity.retailos.platform.web.RequestContext;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.aop.Advisor;
import org.springframework.aop.support.DefaultPointcutAdvisor;
import org.springframework.aop.support.annotation.AnnotationMatchingPointcut;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Role;
import org.springframework.core.Ordered;
import org.springframework.modulith.events.ApplicationModuleListener;

/**
 * Every {@code @ApplicationModuleListener} runs as the shop of the event it handles (TNT-03,
 * ../Doc/security.html#request-context). A listener runs on its own thread after the publisher's
 * commit, or after a restart, or from the retry job: there is no request, so nothing else would set
 * the shop, and its queries would see no shop's rows.
 *
 * <p>This advice wraps the listener method inside the thread hop of {@code @Async} and outside its
 * transaction ({@link Ordered#HIGHEST_PRECEDENCE}; the transaction advice is the lowest), so the
 * {@link RequestContext} has the event's shop before the transaction starts and sets it for
 * row-level security (TNT-02). Its log lines carry the shop too.
 */
@Configuration(proxyBeanMethods = false)
class ListenerContext {

  @Bean
  @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
  static Advisor listenerContextAdvisor() {
    DefaultPointcutAdvisor advisor =
        new DefaultPointcutAdvisor(
            AnnotationMatchingPointcut.forMethodAnnotation(ApplicationModuleListener.class),
            new RunAsTheEventsShop());
    advisor.setOrder(Ordered.HIGHEST_PRECEDENCE);
    return advisor;
  }

  /** Runs the listener with the shop of the domain event among its arguments. */
  static final class RunAsTheEventsShop implements MethodInterceptor {

    @Override
    public Object invoke(MethodInvocation invocation) throws Throwable {
      for (Object argument : invocation.getArguments()) {
        if (argument instanceof DomainEvent event) {
          return RequestContext.forListener(event.tenantId()).call(invocation::proceed);
        }
      }
      // Not a domain event (a framework event): no shop is known, so none is set.
      return invocation.proceed();
    }
  }
}
