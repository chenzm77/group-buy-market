package com.github.chenzm77.marketing.app.port;

import com.github.chenzm77.marketing.api.dto.HomepageWheelDTO;

public interface HomepageWheelCache {
    HomepageWheelDTO current();
    void invalidate();
}
