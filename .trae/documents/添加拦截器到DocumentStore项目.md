# 添加基本拦截器到DocumentStore项目

## 项目分析
- 这是一个Spring Boot项目，使用了Spring MVC
- 项目结构清晰，包含controller、service、mapper等包
- 用户要求只创建一个简单的拦截器文件

## 实现计划

### 1. 创建拦截器类
- 在`com.feng.documentstore.interceptor`包下创建`BasicInterceptor`类
- 实现`HandlerInterceptor`接口
- 提供基本的拦截逻辑，包括：
  - `preHandle`: 请求处理前的逻辑
  - `postHandle`: 请求处理后的逻辑
  - `afterCompletion`: 请求完成后的逻辑
- 添加简单的日志记录功能

### 2. 拦截器功能
- 记录请求开始和结束时间
- 打印请求路径和方法
- 提供基本的请求处理时间统计
- 不包含复杂的业务逻辑，只做基础的拦截和日志记录

## 技术要点
- 使用`@Component`注解标记拦截器类
- 实现`HandlerInterceptor`接口的三个方法
- 使用`System.out.println`或`LoggerFactory`进行日志记录
- 保持代码简洁，只实现基本功能

## 预期效果
- 创建一个独立的拦截器文件
- 提供基本的请求拦截和日志记录功能
- 可以后续通过配置类注册到Spring MVC中使用