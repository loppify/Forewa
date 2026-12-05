package org.rostyslav.forewa.common.error;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {
    @ExceptionHandler(InsufficientRewardBalance.class)
    public ProblemDetail handleInsufficientRewardBalance(InsufficientRewardBalance e) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.CONFLICT);
        problem.setTitle("Insufficient reward balance");
        problem.setDetail("Your reward balance is too low for this spending entry.");
        problem.setProperty("code", "INSUFFICIENT_REWARD_BALANCE");
        return problem;
    }
    @ExceptionHandler(IllegalTimeZone.class)
    public ProblemDetail handleIllegalTimeZoneException(IllegalTimeZone e) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
        problem.setTitle("Illegal time zone");
        problem.setDetail("The provided time zone is invalid.");
        problem.setProperty("code", "INVALID_TIMEZONE");
        return problem;
    }

    @ExceptionHandler(NodeTypeViolation.class)
    public ProblemDetail handleNodeTypeViolation(NodeTypeViolation e) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
        problem.setTitle("Node type violation");
        problem.setDetail("The selected node type is not valid for this operation.");
        problem.setProperty("code", "INVALID_NODE_TYPE");
        return problem;
    }


    @ExceptionHandler(NodeHierarchyCycle.class)
    public ProblemDetail handleNodeHierarchyRecursion(NodeHierarchyCycle e) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.CONFLICT);
        problem.setTitle("Node hierarchy recursion");
        problem.setDetail("The requested hierarchy would create a cycle.");
        problem.setProperty("code", "NODE_HIERARCHY_CYCLE");
        return problem;

    }

    @ExceptionHandler(BadRequest.class)
    public ProblemDetail handleInvalidRequest(BadRequest e) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
        problem.setTitle("Invalid request");
        problem.setDetail("The request contains invalid data.");
        problem.setProperty("code", "INVALID_REQUEST");
        return problem;
    }

    @ExceptionHandler(ActiveGoalAlreadyExists.class)
    public ProblemDetail handleActiveGoalAlreadyExists(ActiveGoalAlreadyExists e) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.CONFLICT);
        problem.setTitle("Active goal already exists");
        problem.setDetail("An active goal already exists.");
        problem.setProperty("code", "ACTIVE_GOAL_ALREADY_EXISTS");
        return problem;
    }

    @ExceptionHandler(ActiveGoalRequired.class)
    public ProblemDetail handleActiveGoalRequired(ActiveGoalRequired e) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.CONFLICT);
        problem.setTitle("Active goal required");
        problem.setDetail("Set an active goal for this skill before starting focus.");
        problem.setProperty("code", "ACTIVE_GOAL_REQUIRED");
        return problem;
    }


    @ExceptionHandler(InvalidGoalTransition.class)
    public ProblemDetail handleInvalidGoalTransition(InvalidGoalTransition e) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.CONFLICT);
        problem.setTitle("Invalid goal");
        problem.setDetail("The goal cannot be changed to the requested state.");
        problem.setProperty("code", "INVALID_GOAL_TRANSITION");
        return problem;
    }

    @ExceptionHandler(SkillNotTrainable.class)
    public ProblemDetail handleSkillNotTrainable(SkillNotTrainable e) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.CONFLICT);
        problem.setTitle("Skill is not trainable");
        problem.setDetail("This skill cannot be trained.");
        problem.setProperty("code", "SKILL_NOT_TRAINABLE");
        return problem;
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ProblemDetail handleDataIntegrityViolation(DataIntegrityViolationException e) {
        Throwable cause = e;
        while (cause != null) {
            if (cause instanceof ConstraintViolationException constraintException) {
                String name = constraintException.getConstraintName();
                if ("one_active_goal_per_skill_constraint".equals(name)) {
                    return handleActiveGoalAlreadyExists(new ActiveGoalAlreadyExists("An active goal already exists."));
                }
                if ("uq_focus_session_one_active_per_user".equals(name)) {
                    return activeFocusConflict();
                }
            }
            cause = cause.getCause();
        }
        throw e;

    }

    @ExceptionHandler(InvalidSkillHierarchy.class)
    public ProblemDetail handleInvalidSkillHierarchy(InvalidSkillHierarchy e) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.CONFLICT);
        problem.setTitle("Invalid skill hierarchy");
        problem.setDetail(e.getMessage() == null
                ? "The requested skill hierarchy is invalid."
                : e.getMessage());
        problem.setProperty("code", "INVALID_SKILL_HIERARCHY");
        return problem;
    }

    @ExceptionHandler(ResourceNotFound.class)
    public ProblemDetail handleResourceNotFound(ResourceNotFound e) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.NOT_FOUND);
        problem.setTitle("Resource not found");
        problem.setDetail("The requested resource could not be found.");
        problem.setProperty("code", "RESOURCE_NOT_FOUND");
        return problem;
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleMethodArgumentNotValid(MethodArgumentNotValidException e) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
        problem.setTitle("Invalid request");
        problem.setDetail("The request contains invalid data.");
        problem.setProperty("code", "VALIDATION_FAILED");
        return problem;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail handleHttpMessageNotReadable(HttpMessageNotReadableException e) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
        problem.setTitle("Invalid request");
        problem.setDetail("The request contains invalid data.");
        problem.setProperty("code", "INVALID_REQUEST");
        return problem;
    }
    @ExceptionHandler(FocusAlreadyActive.class)
    public ProblemDetail handleFocusAlreadyActive(FocusAlreadyActive e) {
        return activeFocusConflict();
    }

    private ProblemDetail activeFocusConflict() {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.CONFLICT);
        problem.setTitle("Active focus already exists");
        problem.setDetail("You already have an active focus session.");
        problem.setProperty("code", "FOCUS_ALREADY_ACTIVE");
        return problem;
    }
    @ExceptionHandler(FocusNotActive.class)
    public ProblemDetail handleFocusNotActive(FocusNotActive e) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.CONFLICT);
        problem.setTitle("Provided focus session is not active.");
        problem.setDetail("The requested focus session is not active.");
        problem.setProperty("code", "FOCUS_NOT_ACTIVE");
        return problem;
    }

    @ExceptionHandler(FocusTransitionError.class)
    public ProblemDetail handleFocusTransitionError(FocusTransitionError e) {
        HttpStatus status = "INVALID_FOCUS_DURATION".equals(e.getCode())
                ? HttpStatus.BAD_REQUEST : HttpStatus.CONFLICT;
        ProblemDetail problem = ProblemDetail.forStatus(status);
        problem.setTitle("Focus session error");
        problem.setDetail(e.getMessage());
        problem.setProperty("code", e.getCode());
        return problem;
    }
}
