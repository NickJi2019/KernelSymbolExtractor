package io.github.nickji2019.kernelsymbolextractor.api.id;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;

public record StableCode(String value) {
    public StableCode {
        if (value == null) throw new ModelConstructionException(ModelConstructionException.Reason.NULL_FIELD, "value");
    }

    @Override
    public boolean equals(Object other) {
        return this == other || other instanceof StableCode that && value.equals(that.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
