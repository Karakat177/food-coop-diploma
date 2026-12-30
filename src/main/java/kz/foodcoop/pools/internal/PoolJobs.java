package kz.foodcoop.pools.internal;

import lombok.RequiredArgsConstructor;
import org.quartz.Job;
import org.quartz.JobExecutionContext;

/** FR-14: runs at the pool deadline. */
@RequiredArgsConstructor
class PoolDeadlineJob implements Job {
    private final PoolService pools;

    @Override
    public void execute(JobExecutionContext c) { pools.onDeadline(c.getMergedJobDataMap().getLong("id")); }
}

/** FR-20: runs when the time to pay is over. */
@RequiredArgsConstructor
class PaymentTimeoutJob implements Job {
    private final PoolService pools;

    @Override
    public void execute(JobExecutionContext c) { pools.onPaymentTimeout(c.getMergedJobDataMap().getLong("id")); }
}
