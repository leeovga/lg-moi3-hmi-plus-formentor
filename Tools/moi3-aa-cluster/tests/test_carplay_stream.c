/*
 * Offline regression tests for the public AIDM parser. No receiver, decoder,
 * vehicle, network or Apple-specific runtime is required.
 * From the repository root:
 *   cc -std=c11 -Wall -Wextra -Werror -pedantic \
 *      -fsanitize=address,undefined -g \
 *      Tools/moi3-aa-cluster/tests/test_carplay_stream.c -o /tmp/test-carplay
 *   /tmp/test-carplay
 * Also run without the sanitizer flags for compilers lacking sanitizer support.
 *
 * The SPS/PPS fixtures are generated from synthetic black frames:
 *   ffmpeg -f lavfi -i color=c=black:s=1280x480:r=1 -frames:v 1 \
 *          -c:v libx264 -profile:v baseline -f h264 fixture.h264
 * The wrong geometry fixture uses 1280x720. No personal data.
 * Slice bytes below are structural test stubs, NOT decodable video.
 */
#include "../carplay_stream.h"
#include <stdio.h>
#include <stdlib.h>

#define CHECK(expr) do { if (!(expr)) { \
    fprintf(stderr, "%s:%d: %s failed\n", __func__, __LINE__, #expr); \
    exit(EXIT_FAILURE); } } while (0)

static const unsigned char config[] = {
    0,0,0,1,0x67,0x42,0xc0,0x1f,0xd9,0x00,0x50,0x0f,0x6c,0x04,0x40,
    0x00,0x00,0x03,0x00,0x40,0x00,0x00,0x03,0x00,0x83,0xc6,0x0c,0x92,
    0,0,0,1,0x68,0xcb,0x83,0xcb,0x20
};
static const unsigned char wrong_geometry[] = {
    0,0,0,1,0x67,0x42,0xc0,0x1f,0xd9,0x00,0x50,0x05,0xbb,0x01,0x10,
    0x00,0x00,0x03,0x00,0x10,0x00,0x00,0x03,0x00,0x20,0xf1,0x83,0x24,0x80,
    0,0,0,1,0x68,0xcb,0x83,0xcb,0x20
};
static const unsigned char idr[] = {0,0,0,1,0x65,0x88};
static const unsigned char predicted[] = {0,0,1,0x41,0x88};
static unsigned char *payload;
static unsigned char *wire;

static struct carplay_stream fresh(void) {
    return (struct carplay_stream){.payload = payload};
}

static void be(unsigned char *p, unsigned n, uint64_t value) {
    while (n) {
        p[--n] = (unsigned char)(value & 0xffU);
        value >>= 8;
    }
}

static void header(unsigned char *dst, unsigned type, uint64_t gen,
                   uint64_t pts, unsigned size, unsigned w,
                   unsigned h, unsigned flags) {
    memcpy(dst, "AIDM", 4);
    be(dst+4, 2, 1); be(dst+6, 2, type);
    be(dst+8, 8, gen); be(dst+16, 8, pts);
    be(dst+24, 4, size); be(dst+28, 4, w);
    be(dst+32, 4, h); be(dst+36, 4, flags);
}

static size_t record(unsigned char *dst, unsigned type, uint64_t gen,
                     uint64_t pts, unsigned flags, const unsigned char *data,
                     size_t len) {
    CHECK(len <= CARPLAY_MAX_BYTES);
    header(dst, type, gen, pts, (unsigned)len,
           type==1 ? 1280 : 0, type==1 ? 480 : 0, flags);
    if (len) memcpy(dst+CARPLAY_HEADER_BYTES, data, len);
    return CARPLAY_HEADER_BYTES+len;
}

static void feed(struct carplay_stream *s, const unsigned char *src,
                 size_t n, int expected, size_t consumed) {
    size_t actual = (size_t)-1;
    CHECK(carplay_feed(s, src, n, &actual) == expected);
    CHECK(actual == consumed);
}

static void send(struct carplay_stream *s, unsigned type, uint64_t gen,
                 uint64_t pts, unsigned flags, const unsigned char *data,
                 size_t len, int expected) {
    size_t n = record(wire, type, gen, pts, flags, data, len);
    feed(s, wire, n, expected, n);
}

static void start(struct carplay_stream *s, uint64_t gen) {
    send(s, 1, gen, 0, 0, config, sizeof config, 1);
    CHECK(s->configured && s->active == gen && s->highest == gen);
    CHECK(!s->has_idr && !s->has_pts);
}

static void normal_session(void) {
    struct carplay_stream s = fresh();
    start(&s, 1);
    send(&s, 2, 1, 100, 0, predicted, sizeof predicted, 4);
    CHECK(!s.has_idr);
    send(&s, 2, 1, 101, 1, idr, sizeof idr, 2);
    CHECK(s.has_idr && s.last_pts == 101);
    send(&s, 2, 1, 101, 0, predicted, sizeof predicted, 2);
    send(&s, 3, 1, 0, 0, NULL, 0, 3);
    CHECK(!s.configured && !s.active && s.highest == 1);
}

static void all_config_splits(void) {
    const size_t n = record(wire, 1, 7, 0, 0, config, sizeof config);
    for (size_t cut = 0; cut < n; ++cut) {
        struct carplay_stream s = fresh();
        feed(&s, wire, cut, 0, cut);
        CHECK(!s.configured);
        feed(&s, wire+cut, n-cut, 1, n-cut);
        CHECK(s.active == 7);
    }
}

static void fragmented_and_combined(void) {
    struct carplay_stream s = fresh();
    size_t a = record(wire, 1, 3, 0, 0, config, sizeof config);
    size_t b = record(wire+a, 2, 3, 50, 1, idr, sizeof idr);
    size_t c = record(wire+a+b, 3, 3, 0, 0, NULL, 0);
    feed(&s, wire, a+b+c, 1, a);
    feed(&s, wire+a, b+c, 2, b);
    feed(&s, wire+a+b, c, 3, c);
    s = fresh();
    for (size_t i = 0; i < a+b+c; ++i) {
        int result = i+1==a ? 1 : i+1==a+b ? 2 : i+1==a+b+c ? 3 : 0;
        feed(&s, wire+i, 1, result, 1);
    }
    CHECK(!s.configured);
}

static void bad_headers(void) {
    struct invalid_header {size_t at; unsigned char value;};
    const struct invalid_header cases[] = {
        {0,'X'}, {5,2}, {7,9}, {15,0}, {23,1},
        {28,1}, {35,0}, {39,1}
    };
    for (size_t i = 0; i < sizeof cases/sizeof cases[0]; ++i) {
        struct carplay_stream s = fresh();
        size_t n = record(wire, 1, 1, 0, 0, config, sizeof config);
        wire[cases[i].at] = cases[i].value;
        feed(&s, wire, n, -1, CARPLAY_HEADER_BYTES);
        CHECK(s.error && !s.configured);
    }
}

static void geometry_and_codec(void) {
    struct carplay_stream s = fresh();
    send(&s, 1, 1, 0, 0, wrong_geometry, sizeof wrong_geometry, -1);
    s = fresh();
    send(&s, 1, 1, 0, 0, config, 28, -1); /* SPS without PPS */
    s = fresh();
    send(&s, 1, 1, 0, 0, config+28, sizeof config-28, -1); /* PPS only */
    s = fresh();
    const unsigned char malformed[] = {0,0,1,0x67,0x42};
    send(&s, 1, 1, 0, 0, malformed, sizeof malformed, -1);
}

static void bad_frame(void) {
    struct carplay_stream s = fresh();
    start(&s, 1);
    send(&s, 2, 1, 1, 1, predicted, sizeof predicted, -1);
    CHECK(s.error);
    s = fresh();
    start(&s, 1);
    const unsigned char forbidden[] = {0,0,1,0xe5,0x88};
    send(&s, 2, 1, 1, 0, forbidden, sizeof forbidden, -1);
    s = fresh();
    start(&s, 1);
    const unsigned char no_slice[] = {0,0,1,0x09,0x10};
    send(&s, 2, 1, 1, 0, no_slice, sizeof no_slice, -1);
}

static void wrong_order(void) {
    struct carplay_stream s = fresh();
    size_t n = record(wire, 2, 1, 1, 1, idr, sizeof idr);
    feed(&s, wire, n, -1, CARPLAY_HEADER_BYTES);
    s = fresh();
    start(&s, 1);
    send(&s, 2, 1, 20, 1, idr, sizeof idr, 2);
    n = record(wire, 2, 1, 19, 0, predicted, sizeof predicted);
    feed(&s, wire, n, -1, CARPLAY_HEADER_BYTES);
    s = fresh();
    start(&s, 2);
    n = record(wire, 2, 1, 20, 1, idr, sizeof idr);
    feed(&s, wire, n, -1, CARPLAY_HEADER_BYTES);
}

static void limits(void) {
    struct carplay_stream s = fresh();
    header(wire, 1, 1, 0, 65537, 1280, 480, 0);
    feed(&s, wire, CARPLAY_HEADER_BYTES, -1, CARPLAY_HEADER_BYTES);
    s = fresh();
    start(&s, 1);
    header(wire, 2, 1, 0, CARPLAY_MAX_BYTES+1U, 0, 0, 0);
    feed(&s, wire, CARPLAY_HEADER_BYTES, -1, CARPLAY_HEADER_BYTES);
    s = fresh();
    start(&s, 1);
    header(wire, 2, 1, 1, CARPLAY_MAX_BYTES, 0, 0, 1);
    memcpy(wire+CARPLAY_HEADER_BYTES, idr, sizeof idr);
    memset(wire+CARPLAY_HEADER_BYTES+sizeof idr, 0x88,
           CARPLAY_MAX_BYTES-sizeof idr);
    feed(&s, wire, CARPLAY_HEADER_BYTES+CARPLAY_MAX_BYTES, 2,
         CARPLAY_HEADER_BYTES+CARPLAY_MAX_BYTES);
}

static void error_is_sticky(void) {
    struct carplay_stream s = fresh();
    size_t n = record(wire, 1, 1, 0, 0, config, sizeof config);
    wire[0] = 'X';
    feed(&s, wire, n, -1, CARPLAY_HEADER_BYTES);
    wire[0] = 'A';
    feed(&s, wire, n, -1, 0);
    s = fresh();
    feed(&s, wire, n, 1, n);
}

static void stop_and_reconfigure(void) {
    struct carplay_stream s = fresh();
    start(&s, 1);
    send(&s, 2, 1, 50, 1, idr, sizeof idr, 2);
    send(&s, 3, 1, 0, 0, NULL, 0, 3);
    start(&s, 2);
    send(&s, 2, 2, 1, 0, predicted, sizeof predicted, 4);
    send(&s, 2, 2, 2, 1, idr, sizeof idr, 2);
    send(&s, 3, 2, 0, 0, NULL, 0, 3);
    size_t n = record(wire, 1, 2, 0, 0, config, sizeof config);
    feed(&s, wire, n, -1, CARPLAY_HEADER_BYTES);
}

int main(void) {
    payload = malloc(CARPLAY_MAX_BYTES);
    wire = malloc(CARPLAY_HEADER_BYTES+CARPLAY_MAX_BYTES);
    CHECK(payload && wire);
    const struct {const char *name; void (*run)(void);} tests[] = {
        {"normal session / first IDR", normal_session},
        {"all CONFIG split positions", all_config_splits},
        {"combined and byte-fragmented stream", fragmented_and_combined},
        {"invalid headers", bad_headers},
        {"SPS/PPS and coded geometry", geometry_and_codec},
        {"invalid frame structure / IDR flag", bad_frame},
        {"packet, generation and PTS order", wrong_order},
        {"size limits and exact maximum", limits},
        {"sticky error and fresh parser", error_is_sticky},
        {"STOP, reconfiguration and replay", stop_and_reconfigure}
    };
    for (size_t i = 0; i < sizeof tests/sizeof tests[0]; ++i) {
        tests[i].run();
        printf("PASS %s\n", tests[i].name);
    }
    printf("%zu/%zu test groups passed\n",
           sizeof tests/sizeof tests[0], sizeof tests/sizeof tests[0]);
    free(wire);
    free(payload);
    return EXIT_SUCCESS;
}
