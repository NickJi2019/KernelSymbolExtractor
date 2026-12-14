package io.github.nickji2019.kernelsymbolextractor.api.id;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import java.util.Objects;

public final class StableCode {
    private final String value;

    public StableCode(String value) {
        if (value == null) throw new ModelConstructionException(ModelConstructionException.Reason.NULL_FIELD, "value");
        this.value = value;
    }

    public String value() { return value; }

    @Override public boolean equals(Object other) { return this == other || other instanceof StableCode that && value.equals(that.value); }
    @Override public int hashCode() { return Objects.hash(value); }
    @Override public String toString() { return value; }
}
