package ru.tsaplev.app.translation

/** Private runtime ABI uses r15 as the operand pointer and r14 as the globals base.
 * libc calls pass through aligned wrappers because VM calls can have either stack alignment.
 * r12/r13 are instruction scratch registers, preserved by recursive runtime helpers.
 */
internal fun nativeRuntime(tags: Map<String, Int>): String = buildString {
    appendLine("""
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
        .Lalloc:
        push rbp
        mov rbp, rsp
        and rsp, -16
        call malloc@PLT
        mov rsp, rbp
        pop rbp
        test rax, rax
        jz .Lerror
        mov rcx, rax
        shr rcx, 48
        test rcx, rcx
        jnz .Lerror
        ret
        .Lerror:
        lea rdi, [rip + .Lerror_message]
        .Lfail:
        and rsp, -16
        call puts@PLT
        mov edi, 1
        call exit@PLT
        ud2
    """.trimIndent())
    for ((label, function) in mapOf("putchar" to "putchar", "printf" to "printf", "getchar" to "getchar", "realloc" to "realloc", "free" to "free")) {
        appendLine("""
            .L$label:
            push rbp
            mov rbp, rsp
            and rsp, -16
            xor eax, eax
            call $function@PLT
            mov rsp, rbp
            pop rbp
            ret
        """.trimIndent())
    }
    appendLine("""
        # Compare tagged values recursively. Arguments rdi/rsi, signed result eax.
        .Lcompare:
        push r12
        push r13
        push rbx
        push rbp
        mov r12, rdi
        mov r13, rsi
        mov rax, rdi
        mov rdx, rsi
        shr rax, 48
        shr rdx, 48
        cmp eax, edx
        jne .Lerror
        test eax, eax
        jz .Lcompare_int
        mov ebp, eax
        shl r12, 16
        shr r12, 16
        shl r13, 16
        shr r13, 16
        cmp ebp, 3
        jne .Lcompare_elements
        mov eax, [r12]
        cmp eax, [r13]
        jne .Lcompare_order
        mov eax, [r12 + 4]
        cmp eax, [r13 + 4]
        jne .Lcompare_order
        .Lcompare_elements:
        xor ebx, ebx
        .Lcompare_loop:
        mov rax, [r12]
        mov rdx, [r13]
        cmp ebp, 3
        jne .Lcompare_lengths
        shr rax, 32
        shr rdx, 32
        .Lcompare_lengths:
        cmp rbx, rax
        jae .Lcompare_size
        cmp rbx, rdx
        jae .Lcompare_size
        cmp ebp, 2
        je .Lcompare_chars
        mov rdi, [r12 + rbx * 8 + 8]
        mov rsi, [r13 + rbx * 8 + 8]
        call .Lcompare
        test eax, eax
        jnz .Lcompare_done
        jmp .Lcompare_next
        .Lcompare_chars:
        movzx eax, BYTE PTR [r12 + rbx + 8]
        cmp al, [r13 + rbx + 8]
        jne .Lcompare_order
        .Lcompare_next:
        inc rbx
        jmp .Lcompare_loop
        .Lcompare_size:
        cmp rax, rdx
        jmp .Lcompare_order
        .Lcompare_int:
        cmp edi, esi
        .Lcompare_order:
        setg al
        setl dl
        movzx eax, al
        movzx edx, dl
        sub eax, edx
        .Lcompare_done:
        pop rbp
        pop rbx
        pop r13
        pop r12
        ret

        # r12=left, r13=right, edi=operator index.
        .Lbinop:
        cmp edi, 5
        jb .Larithmetic
        cmp edi, 10
        ja .Larithmetic
        push rdi
        mov rdi, r12
        mov rsi, r13
        call .Lcompare
        pop rdi
        test eax, eax
        setl cl
        setle dl
        setg r8b
        setge r9b
        sete r10b
        setne r11b
        cmp edi, 5
        je .Lresult_cl
        mov cl, dl
        cmp edi, 6
        je .Lresult_cl
        mov cl, r8b
        cmp edi, 7
        je .Lresult_cl
        mov cl, r9b
        cmp edi, 8
        je .Lresult_cl
        mov cl, r10b
        cmp edi, 9
        je .Lresult_cl
        mov cl, r11b
        .Lresult_cl:
        movzx eax, cl
        ret
        .Larithmetic:
        mov rax, r12
        shr rax, 48
        test eax, eax
        jnz .Lconcat
        mov rax, r12
        call .Lint
        mov rax, r13
        call .Lint
        mov eax, r12d
        cmp edi, 0
        je .Ladd
        cmp edi, 1
        je .Lsubtract
        cmp edi, 2
        je .Lmultiply
        cmp edi, 4
        jbe .Ldivide
        test eax, eax
        setne al
        test r13d, r13d
        setne cl
        cmp edi, 11
        jne .Llogical_or
        and al, cl
        movzx eax, al
        ret
        .Llogical_or:
        or al, cl
        movzx eax, al
        ret
        .Ladd:
        add eax, r13d
        ret
        .Lsubtract:
        sub eax, r13d
        ret
        .Lmultiply:
        imul eax, r13d
        ret
        .Ldivide:
        test r13d, r13d
        jz .Lerror
        cmp eax, 0x80000000
        jne .Ldivide_normal
        cmp r13d, -1
        jne .Ldivide_normal
        xor edx, edx
        jmp .Ldivide_result
        .Ldivide_normal:
        cdq
        idiv r13d
        .Ldivide_result:
        cmp edi, 4
        jne .Ldivide_done
        mov eax, edx
        .Ldivide_done:
        mov eax, eax
        ret

        .Lconcat:
        test edi, edi
        jnz .Lerror
        push rbx
        push rbp
        mov ebx, eax
        cmp ebx, 1
        je .Lconcat_type
        cmp ebx, 2
        jne .Lerror
        .Lconcat_type:
        mov rax, r13
        shr rax, 48
        cmp eax, ebx
        je .Lconcat_ready
        test eax, eax
        jnz .Lerror
        cmp ebx, 2
        jne .Lerror
        # Convert the integer suffix to an allocated ASCII string.
        sub rsp, 32
        mov rdi, rsp
        mov esi, 32
        lea rdx, [rip + .Lint_format]
        mov ecx, r13d
        call .Lsnprintf
        mov ebp, eax
        lea rdi, [rax + 8]
        call .Lalloc
        mov [rax], rbp
        lea rdi, [rax + 8]
        mov rsi, rsp
        mov ecx, ebp
        rep movsb
        add rsp, 32
        mov r13, rax
        mov rdx, 0x2000000000000
        or r13, rdx
        .Lconcat_ready:
        shl r12, 16
        shr r12, 16
        shl r13, 16
        shr r13, 16
        mov rbp, [r12]
        add rbp, [r13]
        mov rdi, rbp
        cmp ebx, 2
        je .Lconcat_allocate
        shl rdi, 3
        .Lconcat_allocate:
        add rdi, 8
        call .Lalloc
        mov [rax], rbp
        lea rdi, [rax + 8]
        lea rsi, [r12 + 8]
        mov rcx, [r12]
        cmp ebx, 2
        je .Lconcat_first
        shl rcx, 3
        .Lconcat_first:
        rep movsb
        lea rsi, [r13 + 8]
        mov rcx, [r13]
        cmp ebx, 2
        je .Lconcat_second
        shl rcx, 3
        .Lconcat_second:
        rep movsb
        mov edx, ebx
        shl rdx, 48
        or rax, rdx
        pop rbp
        pop rbx
        ret
        .Lsnprintf:
        push rbp
        mov rbp, rsp
        and rsp, -16
        xor eax, eax
        call snprintf@PLT
        mov rsp, rbp
        pop rbp
        ret

        # Print a value without a trailing newline.
        .Lwrite:
        push r12
        push r13
        push rbx
        push rbp
        mov r12, rdi
        mov r13, rdi
        shr r13, 48
        test r13d, r13d
        jz .Lwrite_int
        shl r12, 16
        shr r12, 16
        cmp r13d, 2
        je .Lwrite_string
        cmp r13d, 3
        je .Lwrite_sexp
        cmp r13d, 1
        jne .Lerror
        mov edi, 91
        call .Lputchar
        mov rbp, [r12]
        jmp .Lwrite_elements
        .Lwrite_sexp:
        # Recognize proper cons/nil lists before rendering constructors.
        mov rax, r12
        .Lwrite_list_check:
        cmp DWORD PTR [rax], ${tags.getValue("nil")}
        je .Lwrite_list_nil
        cmp DWORD PTR [rax], ${tags.getValue("cons")}
        jne .Lwrite_constructor
        cmp DWORD PTR [rax + 4], 2
        jne .Lwrite_constructor
        mov rax, [rax + 16]
        mov rdx, rax
        shr rdx, 48
        cmp edx, 3
        jne .Lwrite_constructor
        shl rax, 16
        shr rax, 16
        jmp .Lwrite_list_check
        .Lwrite_list_nil:
        cmp DWORD PTR [rax + 4], 0
        jne .Lwrite_constructor
        mov edi, 123
        call .Lputchar
        xor ebx, ebx
        .Lwrite_list_loop:
        cmp DWORD PTR [r12], ${tags.getValue("nil")}
        je .Lwrite_list_close
        test ebx, ebx
        jz .Lwrite_list_element
        mov edi, 44
        call .Lputchar
        mov edi, 32
        call .Lputchar
        .Lwrite_list_element:
        mov rdi, [r12 + 8]
        call .Lwrite
        mov r12, [r12 + 16]
        shl r12, 16
        shr r12, 16
        inc ebx
        jmp .Lwrite_list_loop
        .Lwrite_list_close:
        mov edi, 125
        call .Lputchar
        jmp .Lwrite_done
        .Lwrite_constructor:
        mov eax, [r12]
        lea rdx, [rip + .Ltag_names]
        movsxd rax, DWORD PTR [rdx + rax * 4]
        add rax, rdx
        mov rdi, rax
        call .Lwrite_name
        mov edi, 40
        call .Lputchar
        mov ebp, [r12 + 4]
        .Lwrite_elements:
        xor ebx, ebx
        .Lwrite_loop:
        cmp rbx, rbp
        jae .Lwrite_close
        test rbx, rbx
        jz .Lwrite_element
        mov edi, 44
        cmp r13d, 1
        jne .Lwrite_separator
        mov edi, 59
        .Lwrite_separator:
        call .Lputchar
        mov edi, 32
        call .Lputchar
        .Lwrite_element:
        mov rdi, [r12 + rbx * 8 + 8]
        call .Lwrite
        inc rbx
        jmp .Lwrite_loop
        .Lwrite_close:
        mov edi, 41
        cmp r13d, 1
        jne .Lwrite_closing
        mov edi, 93
        .Lwrite_closing:
        call .Lputchar
        jmp .Lwrite_done
        .Lwrite_string:
        xor ebx, ebx
        .Lwrite_string_loop:
        cmp rbx, [r12]
        jae .Lwrite_done
        movzx edi, BYTE PTR [r12 + rbx + 8]
        call .Lputchar
        inc rbx
        jmp .Lwrite_string_loop
        .Lwrite_int:
        mov esi, r12d
        lea rdi, [rip + .Lint_format]
        call .Lprintf
        .Lwrite_done:
        pop rbp
        pop rbx
        pop r13
        pop r12
        ret
        .Lwrite_name:
        push rbx
        push r12
        mov r12d, [rdi]
        lea rbx, [rdi + 4]
        .Lwrite_name_loop:
        test r12d, r12d
        jz .Lwrite_name_done
        movzx edi, BYTE PTR [rbx]
        call .Lputchar
        inc rbx
        dec r12d
        jmp .Lwrite_name_loop
        .Lwrite_name_done:
        pop r12
        pop rbx
        ret
    """.trimIndent())
    appendLine(".section .rodata\n.Ltag_names:")
    tags.forEach { (_, id) -> appendLine(".long .Ltag$id - .Ltag_names") }
    tags.forEach { (name, id) ->
        val bytes = name.encodeToByteArray()
        appendLine(".Ltag$id: .long ${bytes.size}")
        if (bytes.isNotEmpty()) appendLine(".byte ${bytes.joinToString(",")}")
    }
    appendLine(".text")
    appendLine(nativeInputRuntime(tags))
}
