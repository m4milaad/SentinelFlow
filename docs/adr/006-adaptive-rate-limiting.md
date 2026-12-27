# ADR-006: Adaptive Rate Limiting

## Status
Accepted

## Context
Static rate limiting configurations don't automatically adapt to changing traffic patterns, system conditions, or user behavior. This leads to:
- Over-provisioning (wasting capacity during low traffic)
- Under-provisioning (rejecting legitimate requests during unexpected spikes)
- Manual intervention required for seasonal changes
- Inability to respond to gradual traffic pattern changes
- Missed opportunities for cost optimization

Modern distributed systems experience:
- Variable traffic patterns (daily, weekly, seasonal)
- Dynamic system capacity (auto-scaling, degraded performance)
- Evolving user behavior (new features, changing usage)
- Unpredictable anomalies (sudden spikes, attacks)

## Decision
We have implemented a rule-based adaptive rate limiting system that automatically adjusts rate limits based on multiple signals:

### Phase 1: Rule-Based Adaptive System (Current)
A foundational system using statistical analysis and heuristic rules:

**Components:**
1. **TrafficPatternAnalyzer** - Analyzes historical traffic patterns
   - Trend detection (increasing/decreasing/stable)
   - Volatility calculation (coefficient of variation)
   - Basic seasonality detection
   - Simple time-series prediction

2. **HealthReports** - What the protected services say about themselves
   - CPU, response time P95 and error rate, sent to `POST /api/ratelimit/adaptive/health`
   - Kept in Redis for one minute, so every instance decides the same
   - With several instances of a service, the worst one counts

3. **UserBehaviorModeler** - Tracks user behavior
   - Request rate analysis
   - Burstiness calculation
   - Session duration tracking
   - Time-of-day patterns

4. **AnomalyDetector** - Statistical anomaly detection
   - Z-score based detection (3-sigma rule)
   - Baseline statistics tracking
   - Severity classification (LOW/MEDIUM/HIGH/CRITICAL)
   - Type classification (SPIKE/DROP/SUSTAINED_HIGH/SUSTAINED_LOW)

5. **AdaptiveMLModel** - Rule-based decision engine
   - Feature extraction from multiple signals
   - 5 adaptation rules:
     - Service overloaded (CPU >80%, P95 >2s or errors >5%) → reduce 30%
     - Critical anomaly → reduce 40%
     - High/Medium anomaly → reduce 20%
     - Service reports room (CPU <30% and errors <0.1%) → increase 30%
     - Moderate load (CPU <50%) → increase 10%
   - Confidence scoring
   - Human-readable reasoning

6. **AdaptiveRateLimitEngine** - Orchestration service
   - Scheduled evaluation (5-minute intervals), and within 5 seconds when a service becomes overloaded or recovers
   - Multi-signal aggregation
   - Safety constraints enforcement
   - Manual override capability

### Safety Mechanisms
- **Min/Max Constraints**: Capacity range 10-100,000
- **Max Adjustment Factor**: Limits can't change more than 2x
- **Confidence Threshold**: Decisions require ≥70% confidence
- **Manual Override**: Emergency override capability
- **Gradual Adaptation**: Scheduled intervals prevent thrashing
- **Fail-Safe**: Disabled by default, requires explicit opt-in

### API Enhancements
- **Enhanced Response**: Optional `adaptiveInfo` in `/api/ratelimit/check`
- **Status Endpoint**: `GET /api/ratelimit/adaptive/{key}/status`
- **Manual Override**: `POST /api/ratelimit/adaptive/{key}/override`
- **Remove Override**: `DELETE /api/ratelimit/adaptive/{key}/override`
- **Configuration**: `GET /api/ratelimit/adaptive/config`
- **Health reports**: `POST` and `GET /api/ratelimit/adaptive/health`

### Phase 2: ML-Powered System (Future)
Advanced capabilities to be added:
- TensorFlow/PyTorch model integration
- Advanced time series forecasting (ARIMA, Prophet)
- Reinforcement learning for optimization
- A/B testing framework
- Automated model retraining
- Feature store integration
- Model versioning and registry

## Consequences

### Positive
- **Automatic Optimization**: Limits adapt without manual intervention
- **Cost Efficiency**: Better capacity utilization
- **Improved Availability**: Responds to system stress
- **Anomaly Response**: Automatic protection against unusual patterns
- **Observability**: Detailed reasoning for all decisions
- **Flexibility**: Manual overrides for emergency situations
- **Safety**: Multiple constraints prevent runaway adaptations

### Negative
- **Complexity**: Additional components to maintain
- **Memory Usage**: Traffic history stored per key
- **Learning Period**: Requires 30 days for full historical analysis
- **Configuration**: More settings to tune

### Neutral
- **Optional Feature**: Disabled by default
- **Backward Compatible**: Existing behavior unchanged when disabled
- **Incremental Rollout**: Can enable per-key or pattern

## Implementation Details

### Configuration
```properties
ratelimiter.adaptive.enabled=true
ratelimiter.adaptive.evaluation-interval-ms=300000
ratelimiter.adaptive.min-confidence-threshold=0.7
ratelimiter.adaptive.max-adjustment-factor=2.0
ratelimiter.adaptive.min-capacity=10
ratelimiter.adaptive.max-capacity=100000
ratelimiter.adaptive.learning-window-days=30
ratelimiter.adaptive.min-data-points=1000
```

### Data Flow
1. Traffic events recorded during rate limit checks
2. Scheduled evaluation every 5 minutes
3. Multi-signal analysis (traffic, system, behavior, anomalies)
4. The rules generate adaptation decision
5. Safety constraints applied
6. New limits stored and applied
7. Reasoning logged for observability

## Change in 2.0: health comes from the protected service
Until 2.0 the health was that of SentinelFlow itself. That says nothing about the services it protects: their overload
went unnoticed, and an idle SentinelFlow raised their limits. Now only the services' own reports count. Without a report,
limits are never raised, and are lowered only for unusual traffic.

Measuring the services from outside was rejected: SentinelFlow answers before the request is made and never sees how it
went. Reading their metrics from Prometheus would work, but needs a Prometheus and a query for each service.

## Alternatives Considered

### 1. Static Configuration with Manual Updates
**Rejected**: Doesn't scale, requires constant monitoring, slow to respond

### 2. Simple Auto-Scaling (Load-Based Only)
**Rejected**: Misses behavioral patterns, no anomaly detection, no cost optimization

### 3. External ML Platform (SageMaker, Vertex AI)
**Deferred**: Added complexity and cost, save for Phase 2 if needed

### 4. Fixed Percentile-Based Adaptation
**Rejected**: Too simplistic, doesn't consider multiple signals

## Monitoring & Validation

### Metrics to Track
- Adaptation frequency per key
- Confidence scores over time
- Capacity adjustments (magnitude and direction)
- Manual override frequency
- Anomaly detection accuracy
- System performance impact

### Success Criteria
- Reduced manual configuration changes
- Improved capacity utilization (>80%)
- Faster response to traffic changes (<5 min)
- No increase in false rejections
- <5ms additional latency

## Migration Path
1. **Phase 1a (Current)**: Rule-based system with manual validation
2. **Phase 1b**: Gradual rollout to production keys
3. **Phase 2**: ML model integration for advanced forecasting
4. **Phase 3**: Automated model retraining and A/B testing

## References
- Issue: [FEATURE] Adaptive Rate Limiting with Machine Learning
- Implementation: `adaptive` package
- Tests: `AdaptiveRateLimitControllerTest`, `AnomalyDetectorTest`, `TrafficPatternAnalyzerTest`
- Configuration: `application.properties`

## Date
2025-11-20

## Authors
- GitHub Copilot
- m4milaad
