package io.github.nickji2019.kernelsymbolextractor.cli;

/** Safe diagnostics: locations are structural indices, never supplied field names or file paths. */
final class DocumentException extends IllegalArgumentException {
    final String code;
    final String location;
    DocumentException(String code, String location) {
        super(code + " at " + location);
        this.code = code;
        this.location = location;
    }
}
