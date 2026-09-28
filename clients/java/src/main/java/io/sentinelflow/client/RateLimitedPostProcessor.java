package io.sentinelflow.client;

import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.aop.framework.autoproxy.AbstractBeanFactoryAwareAdvisingPostProcessor;
import org.springframework.aop.support.AopUtils;
import org.springframework.aop.support.DefaultPointcutAdvisor;
import org.springframework.aop.support.annotation.AnnotationMatchingPointcut;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.expression.Expression;
import org.springframework.expression.spel.standard.SpelExpressionParser;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/** Makes {@link RateLimited} work, the same way Spring does it for {@code @Async}. */
class RateLimitedPostProcessor extends AbstractBeanFactoryAwareAdvisingPostProcessor {

    private static final long serialVersionUID = 1L;

    RateLimitedPostProcessor(Supplier<SentinelFlowClient> client) {
        setProxyTargetClass(true);
        setBeforeExistingAdvisors(true); // before a transaction is opened
        this.advisor = new DefaultPointcutAdvisor(
            new AnnotationMatchingPointcut(null, RateLimited.class, true), new Check(client));
    }

    private static final class Check implements MethodInterceptor {

        private final Supplier<SentinelFlowClient> client;
        private final SpelExpressionParser parser = new SpelExpressionParser();
        private final DefaultParameterNameDiscoverer names = new DefaultParameterNameDiscoverer();
        private final Map<String, Expression> expressions = new ConcurrentHashMap<>();

        Check(Supplier<SentinelFlowClient> client) {
            this.client = client;
        }

        @Override
        public Object invoke(MethodInvocation call) throws Throwable {
            Method method = AopUtils.getMostSpecificMethod(call.getMethod(), call.getThis().getClass());
            RateLimited limit = AnnotatedElementUtils.findMergedAnnotation(method, RateLimited.class);
            Object key = expressions.computeIfAbsent(limit.key(), parser::parseExpression).getValue(
                new MethodBasedEvaluationContext(call.getThis(), method, call.getArguments(), names));
            if (key == null || key.toString().isBlank()) {
                throw new IllegalStateException("The key of @RateLimited on " + method + " is empty: " + limit.key());
            }
            RateLimitResult result = client.get().check(key.toString(), limit.tokens());
            if (!result.allowed()) {
                throw new RateLimitExceededException(result);
            }
            return call.proceed();
        }
    }
}
