package app.drift.player;

import android.app.job.*;
import android.content.*;
import java.util.concurrent.Future;

public final class UpdateJob extends JobService {
    static final int ID=2305;
    static final long PERIOD=12*60*60*1000L;
    private Future<?> work;

    static void schedule(Context context){
        JobScheduler scheduler=context.getSystemService(JobScheduler.class);
        if(!Updates.automatic(context)){
            scheduler.cancel(ID);
            return;
        }
        if(scheduler.getPendingJob(ID)==null){
            JobInfo job=new JobInfo.Builder(ID,new ComponentName(context,UpdateJob.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(PERIOD).setPersisted(true).build();
            scheduler.schedule(job);
        }
    }
    @Override public boolean onStartJob(JobParameters params){
        if(!Updates.automatic(this))return false;
        work=Updates.check(this,null,true,()->jobFinished(params,false));
        return work!=null;
    }
    @Override public boolean onStopJob(JobParameters params){
        if(work!=null)work.cancel(true);
        return Updates.automatic(this);
    }
}
