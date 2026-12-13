#define _POSIX_C_SOURCE 200809L

#include "runtime.h"

#include <inttypes.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/types.h>

#define TAG_SHIFT 48
#define POINTER_MASK ((UINT64_C(1) << TAG_SHIFT) - 1)

_Static_assert(offsetof(RuntimeArray, items) == 8, "array header");
_Static_assert(offsetof(RuntimeString, bytes) == 8, "string header");
_Static_assert(offsetof(RuntimeSExpression, items) == 8, "S-expression header");
_Static_assert(offsetof(RuntimeName, bytes) == 4, "constructor name header");
_Static_assert(offsetof(RuntimeConstructors, names) == 16, "constructor table header");

typedef struct Allocation {
    struct Allocation *next;
} Allocation;

static Allocation *allocations;

_Noreturn void runtime_fail(const char *message)
{
    puts(message != NULL ? message : "Stack machine runtime error");
    exit(EXIT_FAILURE);
}

static _Noreturn void runtime_error(void)
{
    runtime_fail(NULL);
}

static void release_allocations(void)
{
    while (allocations != NULL) {
        Allocation *allocation = allocations;
        allocations = allocation->next;
        free(allocation);
    }
}

void *runtime_alloc(size_t size)
{
    if (allocations == NULL && atexit(release_allocations) != 0) {
        runtime_error();
    }
    if (size > SIZE_MAX - sizeof(Allocation)) {
        runtime_error();
    }
    Allocation *allocation = malloc(sizeof(*allocation) + size);
    if (allocation == NULL) {
        runtime_error();
    }
    void *object = allocation + 1;
    if ((uintptr_t)object > POINTER_MASK) {
        free(allocation);
        runtime_error();
    }
    allocation->next = allocations;
    allocations = allocation;
    return object;
}

static unsigned value_tag(RuntimeValue value)
{
    return value >> TAG_SHIFT;
}

static void *value_object(RuntimeValue value)
{
    return (void *)(uintptr_t)(value & POINTER_MASK);
}

static RuntimeValue object_value(enum RuntimeTag tag, const void *object)
{
    return ((uint64_t)tag << TAG_SHIFT) | (uintptr_t)object;
}

static int32_t value_int(RuntimeValue value)
{
    uint32_t bits = (uint32_t)value;
    int32_t integer;
    memcpy(&integer, &bits, sizeof(integer));
    return integer;
}

static int32_t compare_items(const RuntimeValue *left, size_t left_length,
                             const RuntimeValue *right, size_t right_length)
{
    size_t common_length = left_length < right_length ? left_length : right_length;
    for (size_t i = 0; i < common_length; i++) {
        int32_t order = runtime_compare(left[i], right[i]);
        if (order != 0) {
            return order;
        }
    }
    return (left_length > right_length) - (left_length < right_length);
}

int32_t runtime_compare(RuntimeValue left, RuntimeValue right)
{
    unsigned tag = value_tag(left);
    if (tag != value_tag(right)) {
        runtime_error();
    }

    switch (tag) {
    case RUNTIME_INT: {
        int32_t a = value_int(left);
        int32_t b = value_int(right);
        return (a > b) - (a < b);
    }
    case RUNTIME_STRING: {
        const RuntimeString *a = value_object(left);
        const RuntimeString *b = value_object(right);
        size_t common_length = a->length < b->length ? a->length : b->length;
        int order = memcmp(a->bytes, b->bytes, common_length);
        return order != 0 ? order : (a->length > b->length) - (a->length < b->length);
    }
    case RUNTIME_ARRAY: {
        const RuntimeArray *a = value_object(left);
        const RuntimeArray *b = value_object(right);
        return compare_items(a->items, a->length, b->items, b->length);
    }
    case RUNTIME_SEXP: {
        const RuntimeSExpression *a = value_object(left);
        const RuntimeSExpression *b = value_object(right);
        if (a->id != b->id) {
            return a->id < b->id ? -1 : 1;
        }
        if (a->arity != b->arity) {
            return a->arity < b->arity ? -1 : 1;
        }
        return compare_items(a->items, a->arity, b->items, b->arity);
    }
    default:
        runtime_error();
    }
}

typedef struct {
    const RuntimeConstructors *constructors;
    char *line;
    char *cursor;
    const char *end;
    RuntimeValue *items;
    size_t count;
    size_t capacity;
} Parser;

static void release_parser(Parser *parser)
{
    free(parser->items);
    free(parser->line);
}

static _Noreturn void invalid_input(Parser *parser)
{
    release_parser(parser);
    runtime_error();
}

static int is_space(char c)
{
    return c == ' ' || (c >= '\t' && c <= '\r');
}

static void skip_space(Parser *parser)
{
    while (parser->cursor < parser->end && is_space(*parser->cursor)) {
        parser->cursor++;
    }
}

static int consume(Parser *parser, char c)
{
    if (parser->cursor == parser->end || *parser->cursor != c) {
        return 0;
    }
    parser->cursor++;
    return 1;
}

static RuntimeValue make_string(const char *bytes, size_t length)
{
    if (length > SIZE_MAX - sizeof(RuntimeString)) {
        runtime_error();
    }
    RuntimeString *string = runtime_alloc(sizeof(*string) + length);
    string->length = length;
    memcpy(string->bytes, bytes, length);
    return object_value(RUNTIME_STRING, string);
}

static RuntimeValue parse_scalar(Parser *parser)
{
    const char *start = parser->cursor;
    const char *end = start;
    while (parser->cursor < parser->end) {
        char c = *parser->cursor;
        if (c == ',' || c == ';' || c == ']' || c == '}') {
            break;
        }
        parser->cursor++;
        if (!is_space(c)) {
            end = parser->cursor;
        }
    }

    const char *digit = start;
    int negative = digit < end && *digit == '-';
    if (digit < end && (*digit == '+' || negative)) {
        digit++;
    }
    if (digit == end) {
        return make_string(start, end - start);
    }

    uint64_t magnitude = 0;
    uint64_t limit = (uint64_t)INT32_MAX + negative;
    for (; digit < end; digit++) {
        if (*digit < '0' || *digit > '9') {
            return make_string(start, end - start);
        }
        magnitude = magnitude * 10 + (*digit - '0');
        if (magnitude > limit) {
            return make_string(start, end - start);
        }
    }

    uint32_t bits = (uint32_t)magnitude;
    return negative ? UINT32_C(0) - bits : bits;
}

static RuntimeValue parse_quoted_string(Parser *parser)
{
    char *start = parser->cursor;
    char *output = start;
    while (parser->cursor < parser->end) {
        char c = *parser->cursor++;
        if (c == '"') {
            return make_string(start, output - start);
        }
        if (c == '\\') {
            if (parser->cursor == parser->end) {
                invalid_input(parser);
            }
            switch (c = *parser->cursor++) {
            case 'n': c = '\n'; break;
            case 'r': c = '\r'; break;
            case 't': c = '\t'; break;
            case '"':
            case '\\': break;
            default: invalid_input(parser);
            }
        }
        *output++ = c;
    }
    invalid_input(parser);
}

static void append_item(Parser *parser, RuntimeValue value)
{
    if (parser->count == parser->capacity) {
        if (parser->capacity > SIZE_MAX / sizeof(value) / 2) {
            invalid_input(parser);
        }
        size_t capacity = parser->capacity == 0 ? 8 : parser->capacity * 2;
        RuntimeValue *items = realloc(parser->items, capacity * sizeof(value));
        if (items == NULL) {
            invalid_input(parser);
        }
        parser->items = items;
        parser->capacity = capacity;
    }
    parser->items[parser->count++] = value;
}

static RuntimeValue make_array(const RuntimeValue *items, size_t length)
{
    if (length > (SIZE_MAX - sizeof(RuntimeArray)) / sizeof(*items)) {
        runtime_error();
    }
    RuntimeArray *array = runtime_alloc(sizeof(*array) + length * sizeof(*items));
    array->length = length;
    if (length != 0) {
        memcpy(array->items, items, length * sizeof(*items));
    }
    return object_value(RUNTIME_ARRAY, array);
}

static RuntimeValue make_list(const Parser *parser, size_t start)
{
    RuntimeSExpression *nil = runtime_alloc(sizeof(*nil));
    nil->id = parser->constructors->nil;
    nil->arity = 0;
    RuntimeValue tail = object_value(RUNTIME_SEXP, nil);
    for (size_t i = parser->count; i > start; i--) {
        RuntimeSExpression *cons = runtime_alloc(sizeof(*cons) + 2 * sizeof(tail));
        cons->id = parser->constructors->cons;
        cons->arity = 2;
        cons->items[0] = parser->items[i - 1];
        cons->items[1] = tail;
        tail = object_value(RUNTIME_SEXP, cons);
    }
    return tail;
}

static RuntimeValue parse_value(Parser *parser);

static RuntimeValue parse_collection(Parser *parser, char close)
{
    /* Nested collections reuse the scratch buffer above their parent's items. */
    size_t start = parser->count;
    skip_space(parser);
    if (!consume(parser, close)) {
        for (;;) {
            append_item(parser, parse_value(parser));
            skip_space(parser);
            if (consume(parser, close)) {
                break;
            }
            if (!consume(parser, ',') && !consume(parser, ';')) {
                invalid_input(parser);
            }
        }
    }
    size_t length = parser->count - start;
    RuntimeValue value = close == '}' ? make_list(parser, start)
        : make_array(length == 0 ? NULL : parser->items + start, length);
    parser->count = start;
    return value;
}

static RuntimeValue parse_value(Parser *parser)
{
    skip_space(parser);
    if (consume(parser, '"')) {
        return parse_quoted_string(parser);
    }
    if (consume(parser, '[')) {
        return parse_collection(parser, ']');
    }
    if (consume(parser, '{')) {
        return parse_collection(parser, '}');
    }
    return parse_scalar(parser);
}

RuntimeValue runtime_read(const RuntimeConstructors *constructors)
{
    Parser parser = { .constructors = constructors };
    size_t capacity = 0;
    ssize_t length = getline(&parser.line, &capacity, stdin);
    if (length < 0 || ferror(stdin)) {
        invalid_input(&parser);
    }
    if (length > 0 && parser.line[length - 1] == '\n') {
        length--;
    }
    for (ssize_t i = 0; i < length; i++) {
        if ((unsigned char)parser.line[i] > 127) {
            invalid_input(&parser);
        }
    }
    parser.cursor = parser.line;
    parser.end = parser.line + length;
    RuntimeValue result = parse_value(&parser);
    skip_space(&parser);
    if (parser.cursor != parser.end) {
        invalid_input(&parser);
    }
    release_parser(&parser);
    return result;
}

static int is_list(RuntimeValue value, const RuntimeConstructors *constructors)
{
    while (value_tag(value) == RUNTIME_SEXP) {
        const RuntimeSExpression *node = value_object(value);
        if (node->id == constructors->nil) {
            return node->arity == 0;
        }
        if (node->id != constructors->cons || node->arity != 2) {
            break;
        }
        value = node->items[1];
    }
    return 0;
}

static void write_value(RuntimeValue value, const RuntimeConstructors *constructors);

static void write_items(const RuntimeValue *items, size_t length, const char *separator,
                        const RuntimeConstructors *constructors)
{
    for (size_t i = 0; i < length; i++) {
        if (i != 0) {
            fputs(separator, stdout);
        }
        write_value(items[i], constructors);
    }
}

static void write_list(const RuntimeSExpression *node, const RuntimeConstructors *constructors)
{
    putchar('{');
    while (node->id != constructors->nil) {
        write_value(node->items[0], constructors);
        node = value_object(node->items[1]);
        if (node->id != constructors->nil) {
            fputs(", ", stdout);
        }
    }
    putchar('}');
}

static void write_value(RuntimeValue value, const RuntimeConstructors *constructors)
{
    switch (value_tag(value)) {
    case RUNTIME_INT:
        printf("%" PRId32, value_int(value));
        break;
    case RUNTIME_STRING: {
        const RuntimeString *string = value_object(value);
        fwrite(string->bytes, 1, string->length, stdout);
        break;
    }
    case RUNTIME_ARRAY: {
        const RuntimeArray *array = value_object(value);
        putchar('[');
        write_items(array->items, array->length, "; ", constructors);
        putchar(']');
        break;
    }
    case RUNTIME_SEXP: {
        const RuntimeSExpression *node = value_object(value);
        if (node->id >= constructors->count) {
            runtime_error();
        }
        if (is_list(value, constructors)) {
            write_list(node, constructors);
            break;
        }
        const RuntimeName *name = constructors->names[node->id];
        fwrite(name->bytes, 1, name->length, stdout);
        putchar('(');
        write_items(node->items, node->arity, ", ", constructors);
        putchar(')');
        break;
    }
    default:
        runtime_error();
    }
}

void runtime_write(RuntimeValue value, const RuntimeConstructors *constructors)
{
    write_value(value, constructors);
    putchar('\n');
}
