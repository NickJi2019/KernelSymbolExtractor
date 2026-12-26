    // KSE memory-only runtime adaptation. Apache-2.0. No application or filesystem bootstrap.
    public SleighLanguage(byte[] sla) throws IOException, DecoderException {
        if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException();
        if (sla.length == 0 || sla.length > 2 * 1024 * 1024)
            throw new io.github.nickji2019.kernelsymbolextractor.internal.sleigh.runtime.LanguageIdentityException();
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(sla);
            StringBuilder hash = new StringBuilder(64);
            for (byte value : digest) {
                hash.append(Character.forDigit((value >>> 4) & 15, 16));
                hash.append(Character.forDigit(value & 15, 16));
            }
            if (!hash.toString().equals("@KSE_LANGUAGE_SHA256@"))
                throw new io.github.nickji2019.kernelsymbolextractor.internal.sleigh.runtime.LanguageIdentityException();
        } catch (java.security.NoSuchAlgorithmException e) { throw new AssertionError(e); }
        description = new SleighLanguageDescription(new LanguageID("AARCH64:LE:64:v8A"), "KSE isolated AARCH64",
            Processor.findOrPossiblyCreateProcessor("AARCH64"), Endian.LITTLE, Endian.LITTLE,
            64, "v8A", 1, 0, false, Map.of(), List.of(), Map.of());
        defaultSymbols = new ArrayList<>();
        defaultMemoryBlocks = new MemoryBlockDefinition[0];
        compilerSpecDescriptions = new HashMap<>();
        compilerSpecs = new HashMap<>();
        additionalInject = new ArrayList<>();
        contextcache = new ContextCache();
        try (InputStream input = new ByteArrayInputStream(sla); PackedDecode decoder = new PackedDecode()) {
            if (!SlaFormat.isSlaFormat(input)) throw new IOException("SLA header");
            decoder.open(SlaFormat.MAX_FILE_SIZE, "fixed SLA");
            try (InputStream inflated = new java.util.zip.InflaterInputStream(input)) { decoder.ingestStream(inflated); }
            decoder.endIngest();
            decode(decoder);
        }
        registerBuilder = new RegisterBuilder();
        loadRegisters(registerBuilder);
        programCounter = registerBuilder.getRegister("pc");
        xrefRegisters();
        instructProtoMap = new ConcurrentHashMap<>();
        if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException();
    }
