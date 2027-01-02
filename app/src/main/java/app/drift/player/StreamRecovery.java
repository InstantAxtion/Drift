package app.drift.player;

import androidx.media3.common.C;
import androidx.media3.common.ParserException;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;
import java.io.*;
import java.net.*;
import javax.net.ssl.SSLException;

/** Retry inside the Media3 loader. It retains the decoder, buffered samples and
 * next byte offset while reconnecting, even when the activity is not visible. */
@androidx.annotation.OptIn(markerClass=androidx.media3.common.util.UnstableApi.class)
final class StreamRecovery extends DefaultLoadErrorHandlingPolicy {
    private static final int[] DELAYS={0,500,1000,2000,4000,6000,8000,10000};
    @Override public int getMinimumLoadableRetryCount(int dataType){
        return Math.max(DELAYS.length,super.getMinimumLoadableRetryCount(dataType));
    }
    @Override public long getRetryDelayMsFor(LoadErrorInfo info){
        if(Source.web(info.loadEventInfo.dataSpec.uri)){
            if(info.exception instanceof HttpDataSource.InvalidResponseCodeException response){
                int status=response.responseCode;
                if(status==401||status==403||status==410)return C.TIME_UNSET;
            }
            if(temporary(info.exception))return delay(info.errorCount);
        }
        if(info.errorCount>super.getMinimumLoadableRetryCount(info.mediaLoadData.dataType))return C.TIME_UNSET;
        return super.getRetryDelayMsFor(info);
    }
    static long delay(int count){
        return count<1||count>DELAYS.length?C.TIME_UNSET:DELAYS[count-1];
    }
    static boolean temporary(IOException failure){
        for(Throwable t=failure;t!=null;t=t.getCause()){
            if(t instanceof HttpDataSource.InvalidResponseCodeException response){
                int s=response.responseCode;
                return s==408||s==500||s==502||s==503||s==504;
            }
            if(t instanceof SSLException||t instanceof FileNotFoundException||t instanceof ParserException
                    ||t instanceof HttpDataSource.CleartextNotPermittedException
                    ||t instanceof HttpDataSource.InvalidContentTypeException)return false;
            if(t instanceof SocketException||t instanceof SocketTimeoutException||t instanceof EOFException
                    ||t instanceof UnknownHostException||t instanceof NoRouteToHostException)return true;
        }
        return failure instanceof HttpDataSource.HttpDataSourceException;
    }
}
