package ru.tsaplev.app.translation

/** Line reader and recursive parser for the native READ instruction. */
internal fun nativeInputRuntime(tags: Map<String, Int>): String = """
    .Lread:
    push r12
    push r13
    push rbx
    mov edi, 64
    call .Lalloc
    mov r12, rax
    mov r13d, 64
    xor ebx, ebx
    .Lread_loop:
    call .Lgetchar
    cmp eax, -1
    je .Lread_end
    cmp eax, 10
    je .Lread_end
    cmp eax, 127
    ja .Lerror
    mov [r12 + rbx], al
    inc rbx
    lea rax, [rbx + 1]
    cmp rax, r13
    jb .Lread_loop
    shl r13, 1
    mov rdi, r12
    mov rsi, r13
    call .Lrealloc
    test rax, rax
    jz .Lerror
    mov r12, rax
    jmp .Lread_loop
    .Lread_end:
    cmp eax, -1
    jne .Lread_parse
    test rbx, rbx
    jz .Lerror
    .Lread_parse:
    lea r13, [r12 + rbx]
    mov rbx, r12
    call .Lparse_value
    push rax
    call .Lskip_space
    cmp rbx, r13
    jne .Lerror
    mov rdi, r12
    call .Lfree
    pop rax
    pop rbx
    pop r13
    pop r12
    ret

    # rbx is the cursor and r13 is one past the line. Values return in rax.
    .Lskip_space:
    cmp rbx, r13
    jae .Lskip_done
    mov al, [rbx]
    cmp al, 32
    je .Lskip_next
    sub al, 9
    cmp al, 4
    ja .Lskip_done
    .Lskip_next:
    inc rbx
    jmp .Lskip_space
    .Lskip_done:
    ret

    .Lparse_value:
    call .Lskip_space
    cmp rbx, r13
    jae .Lparse_scalar
    mov al, [rbx]
    cmp al, 34
    je .Lparse_quote
    cmp al, 91
    je .Lparse_array
    cmp al, 123
    je .Lparse_list
    .Lparse_scalar:
    mov rdi, rbx
    mov rsi, rbx
    .Lscalar_scan:
    cmp rbx, r13
    jae .Lscalar_end
    mov al, [rbx]
    cmp al, 44
    je .Lscalar_end
    cmp al, 59
    je .Lscalar_end
    cmp al, 93
    je .Lscalar_end
    cmp al, 125
    je .Lscalar_end
    inc rbx
    cmp al, 32
    je .Lscalar_scan
    sub al, 9
    cmp al, 4
    jbe .Lscalar_scan
    mov rsi, rbx
    jmp .Lscalar_scan
    .Lscalar_end:
    sub rsi, rdi
    xor ecx, ecx
    xor r8d, r8d
    xor r9d, r9d
    test rsi, rsi
    jz .Lread_string
    movzx eax, BYTE PTR [rdi]
    cmp al, 45
    jne .Lread_plus
    mov r9d, 1
    inc rcx
    jmp .Lread_digits
    .Lread_plus:
    cmp al, 43
    jne .Lread_digits
    inc rcx
    .Lread_digits:
    cmp rcx, rsi
    jae .Lread_string
    .Lread_digit:
    movzx eax, BYTE PTR [rdi + rcx]
    sub eax, 48
    cmp eax, 9
    ja .Lread_string
    imul r8, r8, 10
    add r8, rax
    mov eax, 2147483648
    cmp r8, rax
    ja .Lread_string
    inc rcx
    cmp rcx, rsi
    jb .Lread_digit
    test r9d, r9d
    jnz .Lread_negative
    cmp r8, 2147483647
    ja .Lread_string
    jmp .Lread_integer
    .Lread_negative:
    neg r8d
    .Lread_integer:
    mov eax, r8d
    ret
    .Lread_string:
    push rdi
    push rsi
    lea rdi, [rsi + 8]
    call .Lalloc
    pop rcx
    pop rsi
    mov [rax], rcx
    lea rdi, [rax + 8]
    rep movsb
    .Ltag_string:
    mov rdx, 0x2000000000000
    or rax, rdx
    ret

    .Lparse_quote:
    inc rbx
    mov rdi, r13
    sub rdi, rbx
    add rdi, 8
    call .Lalloc
    xor ecx, ecx
    .Lquote_next:
    cmp rbx, r13
    jae .Lerror
    mov dl, [rbx]
    inc rbx
    cmp dl, 34
    je .Lquote_done
    cmp dl, 92
    jne .Lquote_store
    cmp rbx, r13
    jae .Lerror
    mov dl, [rbx]
    inc rbx
    cmp dl, 34
    je .Lquote_store
    cmp dl, 92
    je .Lquote_store
    cmp dl, 110
    je .Lquote_lf
    cmp dl, 114
    je .Lquote_cr
    cmp dl, 116
    jne .Lerror
    mov dl, 9
    jmp .Lquote_store
    .Lquote_lf:
    mov dl, 10
    jmp .Lquote_store
    .Lquote_cr:
    mov dl, 13
    .Lquote_store:
    mov [rax + rcx + 8], dl
    inc rcx
    jmp .Lquote_next
    .Lquote_done:
    mov [rax], rcx
    jmp .Ltag_string

    .Lparse_array:
    mov edi, 93
    jmp .Lparse_collection
    .Lparse_list:
    mov edi, 125
    .Lparse_collection:
    push r12
    push rdi
    mov r12, r15
    inc rbx
    call .Lskip_space
    cmp rbx, r13
    jae .Lerror
    mov al, [rbx]
    cmp al, [rsp]
    je .Lcollection_end
    .Lcollection_next:
    call .Lparse_value
    call .Lpush
    call .Lskip_space
    cmp rbx, r13
    jae .Lerror
    mov al, [rbx]
    cmp al, [rsp]
    je .Lcollection_end
    inc rbx
    cmp al, 59
    je .Lcollection_next
    cmp al, 44
    jne .Lerror
    jmp .Lcollection_next
    .Lcollection_end:
    inc rbx
    pop rdi
    cmp edi, 125
    je .Llist_build
    mov rdi, r15
    sub rdi, r12
    add rdi, 8
    call .Lalloc
    mov rcx, r15
    sub rcx, r12
    shr rcx, 3
    mov [rax], rcx
    lea rdi, [rax + 8]
    mov rsi, r12
    rep movsq
    mov r15, r12
    mov rdx, 0x1000000000000
    or rax, rdx
    jmp .Lcollection_done
    .Llist_build:
    mov edi, 8
    call .Lalloc
    mov QWORD PTR [rax], ${tags.getValue("nil")}
    .Llist_tag:
    mov rdx, 0x3000000000000
    or rax, rdx
    cmp r15, r12
    je .Lcollection_done
    push rax
    mov edi, 24
    call .Lalloc
    pop rdx
    mov DWORD PTR [rax], ${tags.getValue("cons")}
    mov DWORD PTR [rax + 4], 2
    sub r15, 8
    mov rcx, [r15]
    mov [rax + 8], rcx
    mov [rax + 16], rdx
    jmp .Llist_tag
    .Lcollection_done:
    pop r12
    ret
""".trimIndent()
