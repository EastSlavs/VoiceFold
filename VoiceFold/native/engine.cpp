// VoiceFold audio engine. A single decode/encode pass, with bounded RAM.
#include <algorithm>
#include <cerrno>
#include <cmath>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <cstdio>
#include <functional>
#include <memory>
#include <string>
#include <stdexcept>
#include <vector>
#include <chrono>
#include <fcntl.h>
#include <sys/stat.h>
#include <unistd.h>
extern "C" {
#include <libavformat/avformat.h>
#include <libavcodec/avcodec.h>
#include <libavutil/opt.h>
#include <libavutil/channel_layout.h>
#include <libswresample/swresample.h>
}
using namespace std;
using i64 = int64_t;
using Tick = function<bool(i64,i64,int)>;
static void ensure(bool ok,const string &why) { if (!ok) throw runtime_error(why); }
static void check(int result, const char *why) {
    if(result >= 0) return;
    char text[160] = {};
    av_strerror(result,text,sizeof(text));
    throw runtime_error(result==AVERROR(ENOSPC) ? "手机空间不足，请清理空间再试" : string(why)+" ("+text+")");
}
struct Packet {AVPacket *p=av_packet_alloc(); ~Packet(){av_packet_free(&p);} };
struct Frame {AVFrame *p=av_frame_alloc(); ~Frame(){av_frame_free(&p);} };
struct SWR {SwrContext *p=nullptr; ~SWR(){swr_free(&p);} };

// Reading the Android document descriptor directly avoids a full-size duplicate WAV.
struct Source {
    int fd=-1, stream=-1;
    i64 size=0,pos=0,duration=0;
    AVIOContext *io=nullptr;
    AVFormatContext *in=nullptr;
    AVCodecContext *dec=nullptr;
    static int readBuffer(void *opaque,uint8_t *dst,int count){
        Source &s=*(Source*)opaque;
        ssize_t r;
        do { r=pread(s.fd,dst,count,s.pos); } while(r<0 && errno==EINTR);
        if (r<=0) return r==0 ? AVERROR_EOF : AVERROR(errno);
        s.pos+=r; return (int)r;
    }
    static i64 seek(void *opaque,i64 off,int whence){
        Source &s=*(Source*)opaque;
        whence&=~AVSEEK_FORCE;
        if(whence==AVSEEK_SIZE) return s.size;
        i64 base=whence==SEEK_SET?0:whence==SEEK_CUR?s.pos:whence==SEEK_END?s.size:-1;
        if(base<0||off < -base || off > INT64_MAX-base) return AVERROR(EINVAL);
        s.pos=base+off;
        return s.pos;
    }
    void openFd(int input){
        fd=input;
        struct stat sb{};
        ensure(fstat(fd,&sb)==0 && S_ISREG(sb.st_mode) && sb.st_size>0,"录音为空或无法读取，请先保存到手机本地");
        size=sb.st_size;
        auto buf=(uint8_t*)av_malloc(65536);
        ensure(buf,"内存不足");
        io=avio_alloc_context(buf,65536,0,this,readBuffer,nullptr,seek);
        if(!io) {av_free(buf);throw runtime_error("内存不足");}
        in=avformat_alloc_context(); ensure(in,"内存不足");
        in->pb=io; in->flags|=AVFMT_FLAG_CUSTOM_IO;
        AVDictionary *opts=nullptr;
        av_dict_set(&opts,"protocol_whitelist","",0);
        int r=avformat_open_input(&in,nullptr,nullptr,&opts);
        av_dict_free(&opts);
        check(r,"无法打开录音，可能格式不支持或文件已损坏");
        check(avformat_find_stream_info(in,nullptr),"读不到音频信息");
        const AVCodec *codec=nullptr;
        stream=av_find_best_stream(in,AVMEDIA_TYPE_AUDIO,-1,-1,&codec,0);
        ensure(stream>=0 && codec,"没有可读取的音轨");
        const auto *st=in->streams[stream];
        dec=avcodec_alloc_context3(codec); ensure(dec,"内存不足");
        check(avcodec_parameters_to_context(dec,st->codecpar),"读取编码参数失败");
        dec->pkt_timebase=st->time_base;
        dec->thread_count=1;
        check(avcodec_open2(dec,codec,nullptr),"无法解码该录音");
        ensure(dec->sample_rate>0 && dec->sample_rate<=768000 && dec->ch_layout.nb_channels>0 && dec->ch_layout.nb_channels<=64,"采样率或声道不支持");
        if(st->duration>0) duration=av_rescale_q(st->duration,st->time_base,AVRational{1,1000});
        else if(in->duration>0) duration=in->duration/1000;
    }
    ~Source(){
        avcodec_free_context(&dec);
        avformat_close_input(&in);
        if(io){av_freep(&io->buffer);avio_context_free(&io);}
    }
};

struct Profile {
    int fmt=0,ch=1,rate=48000,kbps=96,bits=16;
    int silenceMs=0,keepMs=0,threshold=-45,maxSeconds=0;
    i64 limit=95000000;
    const char* codec()const{return fmt==0?"aac":fmt==1?"libmp3lame":fmt==2?"libopus":"flac";}
    const char* ext()const{return fmt==0?"m4a":fmt==1?"mp3":fmt==2?"opus":"flac";}
    const char* mux()const{return fmt==0?"ipod":ext();}
    AVSampleFormat format()const{return fmt<=1?AV_SAMPLE_FMT_FLTP:fmt==2?AV_SAMPLE_FMT_FLT:bits<=16?AV_SAMPLE_FMT_S16:AV_SAMPLE_FMT_S32;}
    Profile(const Source &src,const int *a){
        fmt=a[0]; limit=(i64)a[1]*1000000; kbps=a[2]; ch=a[3]; rate=a[4];
        silenceMs=a[5]; keepMs=a[6]; threshold=a[7]; maxSeconds=a[8];
        ensure(fmt>=0&&fmt<=3&&limit>=1000000&&limit<=100000000&&ch>=0&&ch<=2&&silenceMs>=0&&silenceMs<=15000&&keepMs>=0&&(!silenceMs||keepMs<silenceMs)&&maxSeconds>=0,"参数超出范围");
        int srcRate=src.dec->sample_rate;
        if(fmt==3) {
            bits=max(src.dec->bits_per_raw_sample,src.dec->bits_per_coded_sample)>16?24:16;
            kbps=0;
            if(!rate) rate=min(192000,srcRate);
        }
        if(!rate) rate=srcRate<=16000?16000:srcRate<=24000?24000:srcRate<=32000?32000:srcRate==44100?44100:48000;
        if(fmt==2) rate=48000;
        ensure(rate>=1000 && rate<=192000,"请选择常用采样率");
        // Fit one file when possible. If doing so would make speech muddy, add parts.
        double available = src.duration>0 ? (limit*8.0*0.962)/src.duration : 256;
        if(!ch) ch=src.dec->ch_layout.nb_channels<=1?1:
            (fmt==3 || (kbps ? kbps : available) >= (fmt==2?96:128) ? 2 : 1);
        if(!kbps&&fmt!=3){
            int floorRate=(fmt==2?40:fmt==1?80:64)+(ch-1)*(fmt==2?24:32);
            int best=(fmt==2?64:fmt==1?112:96)+(ch-1)*(fmt==2?48:64);
            double budget=available*max(1.0,ceil(floorRate/max(available,0.000001)));
            kbps=floorRate;
            for(int v : {40,48,56,64,80,96,112,128,160,192,224,256})
                if(v<=budget && v<=best && v>kbps) kbps=v;
        }
        if(fmt==1 && rate<=24000) kbps=min(kbps,160);
        if(fmt==0) kbps=min(kbps, rate*ch*6/1000);
    }
};

struct Part {
    const Profile &p;
    string path;
    AVFormatContext *out=nullptr;
    AVCodecContext *enc=nullptr;
    AVStream *st=nullptr;
    Frame frame;
    Packet packet;
    i64 pts=0, packetCount=0;
    int used=0,unit=0;
    explicit Part(const Profile &pr):p(pr){}
    ~Part(){
        avcodec_free_context(&enc);
        if(out) {if(out->pb) avio_closep(&out->pb);avformat_free_context(out);}
    }
    void openFile(const string &folder,int index){
        path=folder+"/"+to_string(index)+"."+p.ext();
        check(avformat_alloc_output_context2(&out,nullptr,p.mux(),path.c_str()),"无法创建音频容器");
        auto *codec=avcodec_find_encoder_by_name(p.codec());
        ensure(codec,"未找到编码器");
        enc=avcodec_alloc_context3(codec);
        st=avformat_new_stream(out,nullptr);
        ensure(enc && st && frame.p && packet.p,"内存不足");
        av_channel_layout_default(&enc->ch_layout,p.ch);
        enc->sample_fmt=p.format();
        enc->sample_rate=p.rate; enc->time_base={1,p.rate};
        if(p.kbps) enc->bit_rate=p.kbps*1000;
        if(p.fmt==3){enc->bits_per_raw_sample=p.bits;enc->compression_level=5;}
        if(p.fmt==2) {
            check(av_opt_set(enc->priv_data,"vbr","constrained",0),"设置 Opus 编码失败");
            enc->compression_level=8;
        }
        if(out->oformat->flags & AVFMT_GLOBALHEADER) enc->flags|=AV_CODEC_FLAG_GLOBAL_HEADER;
        check(avcodec_open2(enc,codec,nullptr),"当前音质设置不可用");
        st->time_base=enc->time_base;
        check(avcodec_parameters_from_context(st->codecpar,enc),"保存音频参数失败");
        check(avio_open(&out->pb,path.c_str(),AVIO_FLAG_WRITE),"无法创建临时文件");
        check(avformat_write_header(out,nullptr),"无法写入音频文件头");
        unit=enc->frame_size?enc->frame_size:1024;
        frame.p->format=enc->sample_fmt;
        frame.p->sample_rate=p.rate;frame.p->nb_samples=unit;
        check(av_channel_layout_copy(&frame.p->ch_layout,&enc->ch_layout),"设置声道失败");
        check(av_frame_get_buffer(frame.p,0),"分配音频缓冲失败");
    }
    void send(bool draining=false){
        AVFrame *f=frame.p;
        if(!draining){ f->nb_samples=used; f->pts=pts; pts+=used; used=0; }
        check(avcodec_send_frame(enc,draining?nullptr:f),"编码错误");
        for(;;){
            int r=avcodec_receive_packet(enc,packet.p);
            if(r==AVERROR_EOF||r==AVERROR(EAGAIN)) break;
            check(r,"无法生成音频数据");
            av_packet_rescale_ts(packet.p,enc->time_base,st->time_base);
            packet.p->stream_index=st->index;
            check(av_interleaved_write_frame(out,packet.p),"音频写入失败");
            ++packetCount;
            check(out->pb->error,"写入文件失败");
        }
    }
    void add(const float *pcm,int n){
        while(n>0){
            if(used==0){frame.p->nb_samples=unit;check(av_frame_make_writable(frame.p),"音频内存不足");}
            int len=min(unit-used,n);
            auto data=frame.p->data;
            if(p.fmt==0 || p.fmt==1){
                for(int c=0;c<p.ch;c++){
                    float *dst=(float*)data[c]+used;
                    for(int i=0;i<len;i++) dst[i]=pcm[i*p.ch+c];
                }
            } else if (p.fmt==2){
                memcpy((float*)data[0]+used*p.ch,pcm,len*p.ch*sizeof(float));
            } else if(p.bits<=16){
                int16_t *dst=(int16_t*)data[0]+used*p.ch;
                for(int i=0;i<len*p.ch;i++) dst[i]=(int16_t)clamp(lrintf(pcm[i]*32768.0f),-32768L,32767L);
            } else {
                int32_t *dst=(int32_t*)data[0]+used*p.ch;
                for(int i=0;i<len*p.ch;i++) dst[i]=(int32_t)(clamp(lrintf(pcm[i]*8388608.0f),-8388608L,8388607L)*256);
            }
            used+=len; n-=len; pcm+=len*p.ch;
            if(used==unit) send();
        }
    }
    i64 estimatedBytes(){
        // M4A's sample size table is written in the trailer.
        return avio_tell(out->pb) + (p.fmt==0 ? packetCount*4 : 0);
    }
    void finish(){
        if(used>0) send();
        send(true);
        check(av_write_trailer(out),"无法完成文件封装");
        check(out->pb->error,"写入失败");
        check(avio_closep(&out->pb),"保存临时文件失败");
        struct stat sb{};
        ensure(stat(path.c_str(),&sb)==0 && sb.st_size>0,"导出的音频为空");
        ensure(sb.st_size < p.limit,"分段超出大小限制，请减小码率或按时长分段");
    }
};
struct Output {
    const Profile &p;
    string dir;
    unique_ptr<Part> part;
    int count=0;
    i64 written=0,quiet=0;
    Output(const Profile &profile,const string &folder):p(profile),dir(folder){}
    void close(){
        if(part){part->finish();part.reset();quiet=0;}
    }
    void put(const float *data,int n,bool isSoft){
        while(n>0){
            if(!part){
                ensure(count<10000,"分段过多，请调大分段大小或时长");
                part=make_unique<Part>(p);
                part->openFile(dir,++count);
            }
            int len=min(n,max(p.rate/100,1));
            if(p.maxSeconds) len=(int)min<i64>(len,(i64)p.rate*p.maxSeconds-part->pts-part->used);
            part->add(data,len);
            written+=len; data+=len*p.ch;n-=len;
            quiet=isSoft?quiet+len:0;
            const i64 bytes=part->estimatedBytes();
            // Allow for delayed packets, Ogg pages and container headers.
            i64 reserve=p.fmt==3?max<i64>(131072,p.rate*p.ch*4/8):p.fmt==2?69000:32000;
            if(bytes>=p.limit-reserve ||
                (bytes>=p.limit*97/100 && quiet>=p.rate/6) ||
                (p.maxSeconds && part->pts+part->used>=(i64)p.rate*p.maxSeconds))
                close();
        }
    }
};

// Examine short windows, delaying only a candidate pause. Retain its two edges.
// During a long pause we keep a fixed-size ring of the most recent samples.
struct Gate {
    const Profile &p;
    Output &out;
    vector<float> frame,pending,ring;
    int win,minimum,head,tail,cursor=0;
    double level;
    bool longPause=false,anyVoice=false,removed=false;
    i64 received=0;
    Gate(const Profile &pr,Output &o):p(pr),out(o){
        win=max(1,p.rate/100)*p.ch;
        minimum=p.rate*p.silenceMs/1000*p.ch;
        head=p.rate*p.keepMs/2000*p.ch;
        tail=(p.rate*p.keepMs/1000)*p.ch-head;
        level=pow(10.0,p.threshold/20.0);
        frame.reserve(win);pending.reserve(minimum+win);ring.reserve(tail);
    }
    void flushPause(){
        if(longPause) {
            if(tail){
                out.put(ring.data()+cursor,(tail-cursor)/p.ch,true);
                out.put(ring.data(),cursor/p.ch,true);
            }
            longPause=false; cursor=0;
        } else if(!pending.empty()){
            out.put(pending.data(),(int)pending.size()/p.ch,true);
        }
        pending.clear();
    }
    void inspect(){
        if(frame.empty())return;
        double energy=0,peak=0;
        for(float v:frame){energy+=(double)v*v;peak=max(peak,abs((double)v));}
        bool soft=energy < level*level*frame.size() && peak<level*4.0;
        if(!minimum || !soft){
            if(!soft) anyVoice=true;
            flushPause();
            out.put(frame.data(),(int)frame.size()/p.ch,soft);
        } else if(longPause) {
            if(tail) {
                for(float f:frame){ring[cursor++]=f;if(cursor==tail)cursor=0;}
            }
        } else {
            pending.insert(pending.end(),frame.begin(),frame.end());
            if((int)pending.size()>=minimum){
                longPause=removed=true;
                out.put(pending.data(),head/p.ch,true);
                ring.assign(pending.end()-tail,pending.end());
                pending.clear();cursor=0;
            }
        }
        frame.clear();
    }
    void add(const float *f,int n){
        received+=n;
        n*=p.ch;
        while(n>0){
            int k=min(win-(int)frame.size(),n);
            frame.insert(frame.end(),f,f+k);
            f+=k;n-=k;
            if((int)frame.size()==win) inspect();
        }
    }
    void finish(){
        inspect();flushPause();
        ensure(!removed||anyVoice,"整段录音都低于静音阈值。请关闭剪静音或调低阈值后重试");
        ensure(out.written>0,"没有可保存的录音内容");
        out.close();
    }
};
struct Result {i64 inputMs,outputMs,parts,kbps,ch,rate;};
static Result convert(Source &s, const string &dir, const int *params, const Tick &tick) {
    Profile p(s,params);
    Output output(p,dir);
    Gate gate(p,output);
    Frame fr; Packet pkt; SWR convertPcm;
    ensure(fr.p&&pkt.p,"内存不足");
    AVChannelLayout layout{};
    av_channel_layout_default(&layout,p.ch);
    vector<float> pcm;
    int inputRate=0,inputChannels=0,inputFormat=-1;
    auto next=chrono::steady_clock::now();
    auto poll=[&](){
        auto now=chrono::steady_clock::now();
        if(now>=next){
            ensure(tick(gate.received*1000/p.rate,s.duration,output.count),"已取消导出");
            next=now+chrono::milliseconds(150);
        }
    };
    auto resample=[&](AVFrame *f){
        int n=f?f->nb_samples:0;
        if(f && !convertPcm.p){
            inputRate=f->sample_rate>0?f->sample_rate:s.dec->sample_rate;
            inputChannels=f->ch_layout.nb_channels;
            inputFormat=f->format;
            check(swr_alloc_set_opts2(&convertPcm.p,&layout,AV_SAMPLE_FMT_FLT,p.rate,&f->ch_layout,
                (AVSampleFormat)inputFormat,inputRate,0,nullptr),"无法转换采样率");
            check(swr_init(convertPcm.p),"初始化采样率转换失败");
        }
        if(!convertPcm.p) return 0;
        if(f)ensure(f->ch_layout.nb_channels==inputChannels&&f->format==inputFormat&&(!f->sample_rate||f->sample_rate==inputRate),"录音中途切换了音频参数");
        int capacity=max(8192,swr_get_out_samples(convertPcm.p,n));
        ensure(capacity<8000000,"音频帧过大");
        pcm.resize((size_t)capacity*p.ch);
        uint8_t *dst=(uint8_t*)pcm.data();
        int len=swr_convert(convertPcm.p,&dst,capacity,f?(const uint8_t**)f->extended_data:nullptr,n);
        check(len,"处理音频失败");
        if(len)gate.add(pcm.data(),len);
        return len;
    };
    auto decode=[&](AVPacket *packet){
        check(avcodec_send_packet(s.dec,packet),"录音数据损坏，无法解码");
        while(true){
            int r=avcodec_receive_frame(s.dec,fr.p);
            if(r==AVERROR_EOF||r==AVERROR(EAGAIN)) break;
            check(r,"解码录音失败");
            resample(fr.p);av_frame_unref(fr.p);
            poll();
        }
    };
    for(;;){
        poll();
        int r=av_read_frame(s.in,pkt.p);
        if(r==AVERROR_EOF)break;
        check(r,"录音读取中断");
        if(pkt.p->stream_index==s.stream)decode(pkt.p);
        av_packet_unref(pkt.p);
    }
    check(s.io->error,"读取录音时出错");
    decode(nullptr);
    while(resample(nullptr)>0)poll();
    gate.finish();
    return {gate.received*1000/p.rate,output.written*1000/p.rate,output.count,p.kbps,p.ch,p.rate};
}
#ifdef HOST_TEST
int main(int argc,char **argv) {
    if(argc!=12) return 2;
    try {
        int fd=open(argv[1],O_RDONLY); ensure(fd>=0,"无法读文件");
        int params[9]; for(int i=0;i<9;i++)params[i]=atoi(argv[i+3]);
        Source s; s.openFd(fd);
        auto r=convert(s,argv[2],params,[](i64,i64,int){return !getenv("CANCEL");});
        printf("%lld %lld %lld %lld %lld %lld\n",(long long)r.inputMs,(long long)r.outputMs,(long long)r.parts,(long long)r.kbps,(long long)r.ch,(long long)r.rate);
        close(fd);
    }catch(const exception &e){fprintf(stderr,"%s\n",e.what());return 1;}
}
#else
#include <jni.h>
static jlongArray longs(JNIEnv *env,initializer_list<jlong> data) {
    auto a=env->NewLongArray(data.size());
    if(a)env->SetLongArrayRegion(a,0,data.size(),data.begin());
    return a;
}
static jlongArray fail(JNIEnv *env, const char *msg){
    if(!env->ExceptionCheck())env->ThrowNew(env->FindClass("java/io/IOException"),msg);
    return nullptr;
}
extern "C" JNIEXPORT jlongArray JNICALL Java_cn_voicefold_app_Engine_probe(JNIEnv *env,jclass,jint fd) {
    try {
        av_log_set_level(AV_LOG_ERROR);
        Source s;s.openFd(fd);
        return longs(env,{s.duration,s.dec->sample_rate,s.dec->ch_layout.nb_channels,s.size});
    }catch(const exception &e){return fail(env,e.what());}
}
extern "C" JNIEXPORT jlongArray JNICALL Java_cn_voicefold_app_Engine_run(JNIEnv *env,jclass,jint fd,jstring dir,jintArray flags,jobject observer){
    try {
        av_log_set_level(AV_LOG_ERROR);
        ensure(env->GetArrayLength(flags)==9,"参数错误");
        int a[9];env->GetIntArrayRegion(flags,0,9,a);
        auto cls=env->GetObjectClass(observer);
        auto cb=env->GetMethodID(cls,"step","(JJI)Z");
        if(!cb||env->ExceptionCheck())return nullptr;
        const char *str=env->GetStringUTFChars(dir,nullptr);if(!str)return nullptr;
        string folder(str);env->ReleaseStringUTFChars(dir,str);
        Source s;s.openFd(fd);
        auto r=convert(s,folder,a,[&](i64 pos,i64 total,int part){
            jboolean ok=env->CallBooleanMethod(observer,cb,(jlong)pos,(jlong)total,(jint)part);
            return !env->ExceptionCheck()&&ok==JNI_TRUE;
        });
        return longs(env,{r.inputMs,r.outputMs,r.parts,r.kbps,r.ch,r.rate});
    }catch(const exception &e){return fail(env,e.what());}
}
#endif
