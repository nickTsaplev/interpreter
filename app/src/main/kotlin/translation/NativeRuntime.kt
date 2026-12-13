package ru.tsaplev.app.translation

/** VM helpers use r15 for operands. The external wrappers preserve the VM frame in rbp. */
internal fun emitNativeRuntime(emit: (String) -> Unit) {
    emit("""
        .Lpush:
        lea rcx, [rip + .Lstack_end]
        cmp r15, rcx
        jae .Lerror
        mov [r15], rax
        add r15, 8
        ret

        .Lpop:
        lea rcx, [rip + .Lstack]
        cmp r15, rcx
        jbe .Lerror
        sub r15, 8
        mov rax, [r15]
        ret

        .Lint:
        mov rcx, rax
        shr rcx, 32
        test rcx, rcx
        jnz .Lerror
        ret

        .Llength:
        mov rcx, rax
        shr rcx, 48
        cmp ecx, 1
        jb .Lerror
        cmp ecx, 3
        ja .Lerror
        shl rax, 16
        shr rax, 16
        mov rdx, [rax]
        cmp ecx, 3
        jne .Llength_done
        shr rdx, 32
        .Llength_done:
        ret

        .Lelem_address:
        call .Lpop
        call .Lint
        mov r8d, eax
        call .Lpop
        call .Llength
        cmp r8, rdx
        jae .Lerror
        lea rdx, [rax + r8 * 8 + 8]
        cmp ecx, 2
        jne .Lelem_address_done
        lea rdx, [rax + r8 + 8]
        .Lelem_address_done:
        ret

        .Lelem:
        call .Lelem_address
        cmp ecx, 2
        je .Lelem_char
        mov rax, [rdx]
        ret

        .Lelem_char:
        movzx eax, BYTE PTR [rdx]
        ret

        .Lerror:
        xor edi, edi
        .Lfail:
        and rsp, -16
        call runtime_fail@PLT
        ud2
    """)
    for (function in listOf("runtime_alloc", "runtime_compare", "runtime_read", "runtime_write")) {
        emit("""
            .L$function:
            push rbp
            mov rbp, rsp
            and rsp, -16
            call $function@PLT
            mov rsp, rbp
            pop rbp
            ret
        """)
    }
}

internal fun emitConstructorTable(tags: Map<String, Int>, emit: (String) -> Unit) {
    emit("""
        .section .data.rel.ro.local,"aw",@progbits
        .balign 8
        .Lconstructors:
        .long ${tags.size}, ${tags.getValue("cons")}, ${tags.getValue("nil")}, 0
    """)
    for (id in tags.values) emit(".quad .Lconstructor$id")

    emit(".section .rodata")
    for ((name, id) in tags) {
        val bytes = name.encodeToByteArray()
        emit("""
            .balign 4
            .Lconstructor$id:
            .long ${bytes.size}
        """)
        if (bytes.isNotEmpty()) emit(".byte ${bytes.joinToString(",")}")
    }
}
