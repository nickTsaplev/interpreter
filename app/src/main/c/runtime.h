#ifndef INTERPRETER_NATIVE_RUNTIME_H
#define INTERPRETER_NATIVE_RUNTIME_H

#include <stddef.h>
#include <stdint.h>

/*
 * Linux x86-64 System V ABI, little-endian. A value has a type in bits 48–63.
 * Integers have bits 32–63 clear and a signed 32-bit payload. Object tags
 * occupy bits 48–63 and encode the allocation address in bits 0–47.
 */
typedef uint64_t RuntimeValue;

enum RuntimeTag {
    RUNTIME_INT = 0,
    RUNTIME_ARRAY = 1,
    RUNTIME_STRING = 2,
    RUNTIME_SEXP = 3,
};

typedef struct {
    uint64_t length;
    RuntimeValue items[];
} RuntimeArray;

typedef struct {
    uint64_t length;
    unsigned char bytes[];
} RuntimeString;

typedef struct {
    uint32_t id;
    uint32_t arity;
    RuntimeValue items[];
} RuntimeSExpression;

/* Entries are indexed by constructor ID, in language name order. */
typedef struct {
    uint32_t length;
    unsigned char bytes[];
} RuntimeName;

typedef struct {
    uint32_t count;
    uint32_t cons;
    uint32_t nil;
    uint32_t reserved;
    const RuntimeName *names[];
} RuntimeConstructors;

/* Objects are mutable and can be aliased. Allocations live until process exit. */
void *runtime_alloc(size_t size);
_Noreturn void runtime_fail(const char *message);
int32_t runtime_compare(RuntimeValue left, RuntimeValue right);
RuntimeValue runtime_read(const RuntimeConstructors *constructors);
void runtime_write(RuntimeValue value, const RuntimeConstructors *constructors);

#endif
