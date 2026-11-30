package com.nanatsu.nntz;

import software.bernie.geckolib.animatable.GeoEntity;

/** Implemented by every entity of this mod so one model/renderer pair can serve all of them. */
public interface NntzGeo extends GeoEntity {
    NntzEntityDef def();
}
