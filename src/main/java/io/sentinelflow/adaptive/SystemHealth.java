package io.sentinelflow.adaptive;

/**
 * How the service behind a rate limit key is doing. What it did not report is {@link #UNKNOWN}, which is neither
 * a reason to lower limits nor to raise them.
 */
public final class SystemHealth {

    /** Not a number, so every comparison with it is false. */
    public static final double UNKNOWN = Double.NaN;
    
    private double cpuUtilization;
    private double responseTimeP95;
    private double errorRate;
    
    private SystemHealth(Builder builder) {
        this.cpuUtilization = builder.cpuUtilization;
        this.responseTimeP95 = builder.responseTimeP95;
        this.errorRate = builder.errorRate;
    }
    
    public boolean isStressed() {
        return cpuUtilization > 0.8 || responseTimeP95 > 2000 || errorRate > 0.05;
    }

    /** Only a service that says so has room for more. */
    public boolean hasRoom() {
        return cpuUtilization < 0.3 && errorRate < 0.001 && (Double.isNaN(responseTimeP95) || responseTimeP95 <= 500);
    }

    public double getCpuUtilization() {
        return cpuUtilization;
    }
    
    public double getResponseTimeP95() {
        return responseTimeP95;
    }
    
    public double getErrorRate() {
        return errorRate;
    }
    
    public static Builder builder() {
        return new Builder();
    }
    
    public static class Builder {
        private double cpuUtilization = UNKNOWN;
        private double responseTimeP95 = UNKNOWN;
        private double errorRate = UNKNOWN;

        public Builder cpuUtilization(double cpuUtilization) {
            this.cpuUtilization = cpuUtilization;
            return this;
        }
        
        public Builder responseTimeP95(double responseTimeP95) {
            this.responseTimeP95 = responseTimeP95;
            return this;
        }
        
        public Builder errorRate(double errorRate) {
            this.errorRate = errorRate;
            return this;
        }
        
        public SystemHealth build() {
            return new SystemHealth(this);
        }
    }
}
