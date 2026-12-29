`/vendor` and `/odm` are stock images and bring their own policy, so nothing in
this directory reaches the running system. It is only compiled into the recovery
policy, where the boot control HAL, fastbootd and recovery need these labels.
