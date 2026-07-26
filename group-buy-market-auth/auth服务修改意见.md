一、首先就是RpcContextCookieReader这个东西我不要了，刚刚我们也聊过了，我们已经把RpcContext工具类给统一了，我们现在先别搞common包，就在每个服务的trigger包里写各个服务自己的RpcContext工具类就好了，让trigger接口调用从而获取透传过来的参数

二、然后从功能上来讲，这个auth服务初版问题特多，我们鉴权服务就是主要做验证码的、登录、注册、续签以及登出的。

就不应该存在注册的RPC接口，因为我们的不提供注册，而是直接让用户手机号验证码登录，登录接口接入，根据手机号查找用户发现没有注册过就自动给注册一下。

三、你觉得CookieWriter这个工具类我写的合理吗？

这个用RpcContext将这个cookie设置透传回api网关的思路合理吗？
业界一般是这么做的吗？
这个cookie配置的填写到底应不应该我们auth服务做？
这个你给个准话

四、PNVS的配置那里有点奇怪啊

配置应该是这样的：

SignName为恒创联众

TemplateCode为100001

TemplateParam为{"code":"##code##","min":"5"}

我把application.yml改了，你得帮我把AliyunPnvsSmsVerifyProvider两个方法里的set也给改了

五、AuthDomainServiceImpl的login有问题

将login和register合并

当查到userPrincipal == null的时候应该开启自动注册

五、我的user服务更新了api

给auth服务引入最新的user api

把auth服务与user服务通信的防腐层改一下