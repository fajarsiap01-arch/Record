package com.vanta.ffrecorder
import android.content.Context
import android.media.*
import android.media.projection.MediaProjection
import android.os.Build
import java.io.File
import java.nio.ByteBuffer
import kotlin.concurrent.thread
// Capture PCM while recording; encode and mux after the video is finalized.
class PlaybackAudio(private val ctx:Context,private val p:MediaProjection){
 val file=File(ctx.cacheDir,"audio_${System.currentTimeMillis()}.pcm")
 @Volatile private var running=false
 private var record:AudioRecord?=null
 private var worker:Thread?=null
 private val rate=44100
 fun start(){
  check(Build.VERSION.SDK_INT>=29)
  val config=AudioPlaybackCaptureConfiguration.Builder(p).addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_GAME).addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build()
  val size=maxOf(4096,AudioRecord.getMinBufferSize(rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT))
  val a=AudioRecord.Builder().setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()).setBufferSizeInBytes(size).setAudioPlaybackCaptureConfig(config).build()
  record=a
  try{a.startRecording();check(a.recordingState==AudioRecord.RECORDSTATE_RECORDING)}catch(e:Exception){a.release();record=null;throw e}
  running=true
  worker=thread {try{file.outputStream().buffered(65536).use{out->val buf=ByteArray(size);while(running){val n=a.read(buf,0,buf.size);if(n>0)out.write(buf,0,n) else if(n<0)break}}}catch(_:Exception){}}
 }
 fun stop(){running=false;try{record?.stop()}catch(_:Exception){};worker?.join(2000);record?.release();record=null}
 fun merge(video:File):File{
  check(file.length()>0)
  val out=File(ctx.cacheDir,"merged_${System.currentTimeMillis()}.mp4")
  val ex=MediaExtractor();val mux=MediaMuxer(out.absolutePath,MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
  val enc=MediaCodec.createEncoderByType("audio/mp4a-latm")
  var muxStarted=false
  try{
   ex.setDataSource(video.absolutePath)
   val vt=(0 until ex.trackCount).first{ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/")==true}
   val vtrack=mux.addTrack(ex.getTrackFormat(vt));ex.selectTrack(vt)
   val fmt=MediaFormat.createAudioFormat("audio/mp4a-latm",rate,1)
   fmt.setInteger(MediaFormat.KEY_AAC_PROFILE,MediaCodecInfo.CodecProfileLevel.AACObjectLC);fmt.setInteger(MediaFormat.KEY_BIT_RATE,128000)
   enc.configure(fmt,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);enc.start()
   var atrack=-1;var inputDone=false;var outputDone=false;var samples=0L
   val info=MediaCodec.BufferInfo();val buf=ByteBuffer.allocate(1024*1024)
   file.inputStream().use{input->
    var deadline=android.os.SystemClock.elapsedRealtime()+120000L
    while(!outputDone){
     check(android.os.SystemClock.elapsedRealtime()<deadline){"Audio encoding timeout"}
     if(!inputDone){
      val idx=enc.dequeueInputBuffer(10000)
      if(idx>=0){deadline=android.os.SystemClock.elapsedRealtime()+120000L;val b=enc.getInputBuffer(idx)!!;b.clear();val bytes=ByteArray(minOf(b.remaining(),8192));val n=input.read(bytes)
       if(n<0){enc.queueInputBuffer(idx,0,0,samples*1000000/rate,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputDone=true}
       else{b.put(bytes,0,n);enc.queueInputBuffer(idx,0,n,samples*1000000/rate,0);samples+=n/2}}
     }
     val idx=enc.dequeueOutputBuffer(info,10000)
     if(idx==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
      atrack=mux.addTrack(enc.outputFormat);mux.start();muxStarted=true
      val vi=MediaCodec.BufferInfo()
      while(true){buf.clear();val n=ex.readSampleData(buf,0);if(n<0)break
       vi.set(0,n,ex.sampleTime,ex.sampleFlags);mux.writeSampleData(vtrack,buf,vi);ex.advance()}
     }else if(idx>=0){
      deadline=android.os.SystemClock.elapsedRealtime()+120000L
      val b=enc.getOutputBuffer(idx)!!
      if(info.size>0&&atrack>=0&&(info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){b.position(info.offset);b.limit(info.offset+info.size);mux.writeSampleData(atrack,b,info)}
      outputDone=(info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;enc.releaseOutputBuffer(idx,false)
     }
    }
   }
   mux.stop();muxStarted=false;return out
  }catch(e:Exception){out.delete();throw e}
  finally{try{enc.stop()}catch(_:Exception){};enc.release();ex.release();if(muxStarted)try{mux.stop()}catch(_:Exception){};mux.release()}
 }
}
