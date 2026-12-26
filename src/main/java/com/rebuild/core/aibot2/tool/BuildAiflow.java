/*!
Copyright (c) Ruifang Tech <http://ruifang-tech.com/> and/or its owners. All rights reserved.
*/

package com.rebuild.core.aibot2.tool;

import com.rebuild.core.privileges.AdminGuard;

/**
 * @author RB
 * @since 4.6
 */
public class BuildAiflow extends RbvTool implements AdminGuard {

    @Override
    public boolean isNeedConfirm() {
        return true;
    }

    @Override
    public boolean isOnDemand() {
        return true;
    }

}
