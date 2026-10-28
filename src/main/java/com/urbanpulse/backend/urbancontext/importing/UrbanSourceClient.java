package com.urbanpulse.backend.urbancontext.importing;
import com.urbanpulse.backend.urbancontext.UrbanSource;
public interface UrbanSourceClient { byte[] download(UrbanSource source) throws java.io.IOException; }
