/*
 * Offline executable only. Reuse the repository's synthetic H264/AIDM test
 * records; export parser metadata, never pixels/phone/vehicle data.
 * Slice bytes in the original fixture are structural stubs, NOT video.
 */
#define main original_parser_regression_main
#include "../../Tools/moi3-aa-cluster/tests/test_carplay_stream.c"
#undef main
#include <inttypes.h>

static void emit(struct carplay_stream *s, unsigned type, uint64_t gen, uint64_t pts, unsigned flags,
                 const unsigned char *data,size_t len,int expected,uint64_t serial) {
    size_t n=record(wire,type,gen,pts,flags,data,len),consumed=0;
    int before=s->has_idr;
    int code=carplay_feed(s,wire,n,&consumed);
    CHECK(code==expected);
    if(code>=0) CHECK(consumed==n);
    const char *event=code==1?"CONFIG":code==4?"SKIPPED_PRE_IDR":code==3?"END":
        code==2?(!before&&s->has_idr?"FIRST_IDR":"FRAME"):"MALFORMED";
    printf("%" PRIu64 " %" PRIu64 " %s\n",serial,gen,event);
}
int main(void){
    payload=malloc(CARPLAY_MAX_BYTES);wire=malloc(CARPLAY_HEADER_BYTES+CARPLAY_MAX_BYTES);
    CHECK(payload&&wire);
    struct carplay_stream s=fresh();
    emit(&s,1,1,0,0,config,sizeof config,1,1);
    emit(&s,2,1,100,0,predicted,sizeof predicted,4,2);
    emit(&s,2,1,101,1,idr,sizeof idr,2,3);
    emit(&s,2,1,102,0,predicted,sizeof predicted,2,4);
    emit(&s,1,2,0,0,config,sizeof config,1,5);
    emit(&s,2,2,200,1,idr,sizeof idr,2,6);
    emit(&s,3,2,0,0,NULL,0,3,7);
    emit(&s,1,3,0,0,wrong_geometry,sizeof wrong_geometry,-1,8);
    free(payload);free(wire);return 0;
}
